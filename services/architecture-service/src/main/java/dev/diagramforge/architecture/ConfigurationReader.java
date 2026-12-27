package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureNode.ComponentType;

import jakarta.validation.constraints.*;

import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.events.*;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.StringReader;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

@Component
class ConfigurationReader {
    enum Format {
        COMPOSE,
        OPENAPI,
        KUBERNETES,
        SPRING_YAML,
        SPRING_PROPERTIES
    }

    enum Relation {
        STARTUP_ORDER,
        CONFIGURED_CONNECTION
    }

    enum PortScope {
        SERVICE,
        CONTAINER,
        PUBLISHED
    }

    record Upload(
            @NotNull Format format,
            @jakarta.validation.constraints.Pattern(regexp = "[a-zA-Z0-9][a-zA-Z0-9._-]{0,79}")
                    String entity,
            @NotBlank @Size(max = 100000) String text) {}

    record Port(int number, String protocol, PortScope scope) {}

    record Endpoint(String method, String path) {}

    record Service(
            String name,
            List<String> images,
            List<Port> ports,
            List<String> networks,
            List<String> technologies,
            List<Endpoint> endpoints,
            List<String> protocols,
            ComponentType type,
            boolean inventory,
            List<Integer> inputs) {}

    record Link(
            String from, String to, Relation relation, String protocol, Integer port, int input) {}

    record Observation(Map<String, Service> services, List<Link> links) {}

    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9._-]{0,79}");
    private static final Pattern IMAGE =
            Pattern.compile(
                    "(?:[a-z0-9.-]+(?::[0-9]{1,5})?/)*[a-z0-9][a-z0-9._-]*(?::[A-Za-z0-9][A-Za-z0-9._-]{0,79})?(?:@sha256:[a-f0-9]{64})?");
    private static final Pattern PATH =
            Pattern.compile(
                    "(?:/(?:[A-Za-z][A-Za-z0-9_-]{0,39}|\\{[A-Za-z][A-Za-z0-9_-]{0,39}\\})?)+");
    private static final Set<String> METHODS =
            Set.of("get", "post", "put", "patch", "delete", "options", "head", "trace");
    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    private static class Facts {
        final String name;
        final Set<String> images = new LinkedHashSet<>(),
                networks = new LinkedHashSet<>(),
                technologies = new LinkedHashSet<>(),
                protocols = new LinkedHashSet<>();
        final Set<Port> ports = new LinkedHashSet<>();
        final Set<Endpoint> endpoints = new LinkedHashSet<>();
        final Set<Integer> inputs = new LinkedHashSet<>();
        boolean inventory;

        Facts(String name) {
            this.name = name;
        }

        Service freeze() {
            return new Service(
                    name,
                    List.copyOf(images),
                    List.copyOf(ports),
                    List.copyOf(networks),
                    List.copyOf(technologies),
                    List.copyOf(endpoints),
                    List.copyOf(protocols),
                    technologies.size() == 1
                            ? kind(technologies.iterator().next())
                            : ComponentType.CUSTOM,
                    inventory,
                    List.copyOf(inputs));
        }
    }

    Observation read(List<Upload> uploads) {
        var entities = new TreeMap<String, Facts>();
        var links = new LinkedHashSet<Link>();
        int size = 0;
        for (int index = 0; index < uploads.size(); index++) {
            var file = uploads.get(index);
            int input = index + 1;
            size += file.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (size > 100000) throw GraphErrors.invalid("CONFIGURATION_SIZE_LIMIT");
            try {
                if (file.format() == Format.SPRING_PROPERTIES) {
                    var p =
                            new Properties() {
                                @Override
                                public synchronized Object put(Object key, Object value) {
                                    if (containsKey(key)) throw new IllegalArgumentException();
                                    return super.put(key, value);
                                }
                            };
                    p.load(new StringReader(file.text()));
                    spring(file.entity(), p, input, entities, links);
                    continue;
                }
                var docs = documents(file);
                switch (file.format()) {
                    case COMPOSE -> compose(docs.getFirst(), input, entities, links);
                    case OPENAPI -> openapi(file.entity(), docs.getFirst(), input, entities);
                    case KUBERNETES -> kubernetes(docs, input, entities);
                    case SPRING_YAML -> {
                        springDocuments(file.entity(), docs, input, entities, links);
                    }
                    default -> throw new IllegalArgumentException();
                }
            } catch (RuntimeException | java.io.IOException invalid) {
                // Parser errors can contain raw values. Return a constant code and the ordinal
                // only.
                throw GraphErrors.invalid("INVALID_CONFIGURATION_FILE_" + input);
            }
        }
        if (entities.size() > 100
                || links.size() > 300
                || entities.values().stream()
                        .anyMatch(
                                f ->
                                        f.endpoints.size() > 200
                                                || f.ports.size() > 50
                                                || f.images.size() > 20
                                                || f.networks.size() > 50))
            throw GraphErrors.invalid("OBSERVATION_LIMIT");
        var frozen = new LinkedHashMap<String, Service>();
        entities.forEach((name, facts) -> frozen.put(name, facts.freeze()));
        return new Observation(Collections.unmodifiableMap(frozen), List.copyOf(links));
    }

    static List<Map<?, ?>> documents(Upload file) {
        if (file.format() == Format.OPENAPI && file.text().stripLeading().startsWith("{")) {
            // Bound JSON nesting and reject duplicate keys using the same preflight as YAML.
            scanYaml(file.text());
            return Collections.singletonList(map(JSON.readValue(file.text(), Map.class)));
        }
        var parser = scanYaml(file.text());
        var docs = new ArrayList<Map<?, ?>>();
        for (var value : parser.loadAll(file.text())) {
            if (value == null) continue;
            var doc = map(value);
            if (doc.isEmpty() || docs.size() >= 64) throw new IllegalArgumentException();
            docs.add(doc);
        }
        if (docs.isEmpty()
                || (file.format() == Format.COMPOSE || file.format() == Format.OPENAPI)
                        && docs.size() != 1) throw new IllegalArgumentException();
        return docs;
    }

    private static Yaml scanYaml(String text) {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(24);
        options.setCodePointLimit(100000);
        var yaml = new Yaml(new SafeConstructor(options));
        int depth = 0, count = 0;
        for (var event : yaml.parse(new StringReader(text))) {
            if (++count > 35000
                    || event instanceof AliasEvent
                    || event instanceof NodeEvent node && node.getAnchor() != null)
                throw new IllegalArgumentException();
            if (event instanceof ScalarEvent scalar
                    && (scalar.getTag() != null || "<<".equals(scalar.getValue())))
                throw new IllegalArgumentException();
            if (event instanceof CollectionStartEvent start
                    && (start.getTag() != null || ++depth > 24))
                throw new IllegalArgumentException();
            if (event instanceof CollectionEndEvent) depth--;
        }
        return yaml;
    }

    private void compose(Map<?, ?> root, int input, Map<String, Facts> entities, Set<Link> links) {
        if (!root.containsKey("services")) throw new IllegalArgumentException();
        for (var item : map(root.get("services")).entrySet()) {
            String name = requiredName(item.getKey());
            var body = map(item.getValue());
            var facts = entity(name, input, entities);
            facts.inventory = true;
            image(facts, body.get("image"));
            for (var port : list(body.get("expose"))) containerPort(facts, port);
            for (var port : list(body.get("ports"))) composePort(facts, port);
            for (var network : keysOrItems(body.get("networks"))) {
                var safe = name(network);
                if (safe != null) facts.networks.add(safe);
            }
            for (var dependency : keysOrItems(body.get("depends_on"))) {
                String target = name(dependency);
                if (target != null && !name.equals(target))
                    links.add(new Link(name, target, Relation.STARTUP_ORDER, null, null, input));
            }
            // Environment lists and maps can carry credentials. Inspect only known connection
            // fields.
            var env = new Properties();
            Object value = body.get("environment");
            if (value instanceof Map<?, ?> m)
                m.forEach(
                        (k, v) -> {
                            if (k instanceof String key && v instanceof String s)
                                env.setProperty(key, s);
                        });
            for (var line : list(value))
                if (line instanceof String s && s.contains("=")) {
                    int cut = s.indexOf('=');
                    env.setProperty(s.substring(0, cut), s.substring(cut + 1));
                }
            connections(facts, env, input, links);
        }
    }

    private void kubernetes(List<Map<?, ?>> roots, int input, Map<String, Facts> entities) {
        var workloads = new LinkedHashMap<Facts, Map<?, ?>>();
        var documents = new ArrayList<Map<?, ?>>(roots);
        for (var root : roots)
            if ("List".equals(root.get("kind")))
                for (var item : list(root.get("items"))) documents.add(map(item));
        var services = new ArrayList<Map<?, ?>>();
        for (var root : documents) {
            if ("Service".equals(root.get("kind"))) {
                services.add(root);
                continue;
            }
            var kind = root.get("kind");
            if (!(kind instanceof String k)
                    || !Set.of("Pod", "Deployment", "StatefulSet", "DaemonSet", "Job", "CronJob")
                            .contains(k)) continue;
            var spec = map(root.get("spec"));
            var template =
                    switch (k) {
                        case "Pod" -> root;
                        case "CronJob" ->
                                map(map(map(spec.get("jobTemplate")).get("spec")).get("template"));
                        default -> map(spec.get("template"));
                    };
            var facts = entity(kubeName(root), input, entities);
            facts.inventory = true;
            workloads.put(facts, map(map(template.get("metadata")).get("labels")));
            for (var container : list(map(template.get("spec")).get("containers"))) {
                var entry = map(container);
                image(facts, entry.get("image"));
                for (var port : list(entry.get("ports"))) {
                    var p = map(port);
                    addPort(facts, p.get("containerPort"), p.get("protocol"), PortScope.CONTAINER);
                }
            }
        }
        for (var service : services) {
            var spec = map(service.get("spec"));
            String scoped = kubeName(service);
            var facts = entity(scoped, input, entities);
            facts.inventory = true;
            var selector = map(spec.get("selector"));
            var targets =
                    workloads.entrySet().stream()
                            .filter(
                                    entry ->
                                            !selector.isEmpty()
                                                    && namespace(entry.getKey().name)
                                                            .equals(namespace(scoped))
                                                    && entry.getValue()
                                                            .entrySet()
                                                            .containsAll(selector.entrySet()))
                            .toList();
            if (targets.size() == 1)
                facts.technologies.addAll(targets.getFirst().getKey().technologies);
            for (var port : list(spec.get("ports"))) {
                var p = map(port);
                addPort(facts, p.get("port"), p.get("protocol"), PortScope.SERVICE);
                addPort(facts, p.get("targetPort"), p.get("protocol"), PortScope.CONTAINER);
                addPort(facts, p.get("nodePort"), p.get("protocol"), PortScope.PUBLISHED);
            }
        }
    }

    private static String kubeName(Map<?, ?> root) {
        var m = map(root.get("metadata"));
        String service = requiredName(m.get("name"));
        if (!m.containsKey("namespace") || "default".equals(m.get("namespace"))) return service;
        return requiredName(m.get("namespace")) + "/" + service;
    }

    private static String namespace(String name) {
        return name.contains("/") ? name.substring(0, name.indexOf('/')) : "default";
    }

    private void openapi(String name, Map<?, ?> root, int input, Map<String, Facts> entities) {
        if (!root.containsKey("openapi") && !root.containsKey("swagger"))
            throw new IllegalArgumentException();
        var facts = entity(requiredName(name), input, entities);
        for (var route : map(root.get("paths")).entrySet()) {
            if (!(route.getKey() instanceof String path)
                    || path.length() > 160
                    || !PATH.matcher(path).matches()) continue;
            for (var method : map(route.getValue()).keySet())
                if (method instanceof String m && METHODS.contains(m))
                    facts.endpoints.add(new Endpoint(m.toUpperCase(Locale.ROOT), path));
        }
        for (var server : list(root.get("servers"))) web(facts, map(server).get("url"));
        for (var scheme : list(root.get("schemes")))
            web(facts, scheme instanceof String s ? s + "://" : null);
    }

    private static void web(Facts facts, Object url) {
        if (url instanceof String s && s.startsWith("https://")) facts.protocols.add("HTTPS");
        else if (url instanceof String s && s.startsWith("http://")) facts.protocols.add("HTTP");
    }

    private void springDocuments(
            String override,
            List<Map<?, ?>> docs,
            int input,
            Map<String, Facts> entities,
            Set<Link> links) {
        var profiles = new ArrayList<Properties>();
        for (var doc : docs) {
            var properties = new Properties();
            flatten("", doc, properties);
            profiles.add(properties);
        }
        // An unnamed profile block belongs to the application's sole declared identity.
        var identities =
                profiles.stream()
                        .map(p -> p.getProperty("spring.application.name"))
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        for (var properties : profiles) {
            String name = override;
            if (name == null
                    && properties.getProperty("spring.application.name") == null
                    && identities.size() == 1) name = identities.getFirst();
            spring(name, properties, input, entities, links);
        }
    }

    private void spring(
            String override,
            Properties props,
            int input,
            Map<String, Facts> entities,
            Set<Link> links) {
        var facts =
                entity(
                        override == null
                                ? requiredName(props.get("spring.application.name"))
                                : requiredName(override),
                        input,
                        entities);
        facts.technologies.add("Spring Boot");
        String tls = props.getProperty("server.ssl.enabled");
        if ("true".equalsIgnoreCase(tls)) facts.protocols.add("HTTPS");
        if ("false".equalsIgnoreCase(tls)) facts.protocols.add("HTTP");
        addPort(facts, props.get("server.port"), null, PortScope.SERVICE);
        connections(facts, props, input, links);
    }

    private static void connections(Facts from, Properties props, int input, Set<Link> links) {
        for (String key :
                List.of(
                        "spring.datasource.url",
                        "SPRING_DATASOURCE_URL",
                        "spring.r2dbc.url",
                        "SPRING_R2DBC_URL",
                        "spring.data.redis.url",
                        "SPRING_DATA_REDIS_URL",
                        "spring.redis.url",
                        "SPRING_REDIS_URL")) {
            String value = props.getProperty(key);
            if (value == null || value.length() > 1024 || value.contains("$")) continue;
            if (value.startsWith("jdbc:") || value.startsWith("r2dbc:"))
                value = value.substring(value.indexOf(':') + 1);
            try {
                var uri = URI.create(value);
                String protocol =
                        switch (Objects.toString(uri.getScheme(), "")) {
                            case "postgresql", "mysql", "mariadb" -> "SQL";
                            case "redis", "rediss" -> "RESP";
                            default -> null;
                        };
                if (protocol != null)
                    connect(from, uri.getHost(), uri.getPort(), protocol, input, links);
            } catch (IllegalArgumentException ignored) {
                // Nonliteral, unsupported or unresolved configuration is absent from the
                // projection.
            }
        }
        host(
                from,
                props,
                input,
                links,
                "spring.rabbitmq.host",
                "spring.rabbitmq.port",
                "SPRING_RABBITMQ_HOST",
                "SPRING_RABBITMQ_PORT",
                "AMQP");
        host(
                from,
                props,
                input,
                links,
                "spring.data.redis.host",
                "spring.data.redis.port",
                "SPRING_DATA_REDIS_HOST",
                "SPRING_DATA_REDIS_PORT",
                "RESP");
        host(
                from,
                props,
                input,
                links,
                "spring.redis.host",
                "spring.redis.port",
                "SPRING_REDIS_HOST",
                "SPRING_REDIS_PORT",
                "RESP");
        String brokers =
                props.getProperty(
                        "spring.kafka.bootstrap-servers",
                        props.getProperty("SPRING_KAFKA_BOOTSTRAP_SERVERS", ""));
        for (String broker : brokers.split(",", 32)) {
            String[] pair = broker.strip().split(":", 2);
            connect(from, pair[0], pair.length == 2 ? port(pair[1]) : -1, "Kafka", input, links);
        }
    }

    private static void host(
            Facts from,
            Properties props,
            int input,
            Set<Link> links,
            String key,
            String port,
            String env,
            String envPort,
            String protocol) {
        connect(
                from,
                props.getProperty(key, props.getProperty(env)),
                port(props.getProperty(port, props.getProperty(envPort))),
                protocol,
                input,
                links);
    }

    private static void connect(
            Facts from, String raw, int port, String protocol, int input, Set<Link> links) {
        // Limit to single-label service names. Public addresses, IPs, JDBC options and credentials
        // are never returned.
        if (raw == null
                || !raw.matches("[A-Za-z][A-Za-z0-9-]{0,79}")
                || "localhost".equalsIgnoreCase(raw)) return;
        String scope = namespace(from.name);
        String target = "default".equals(scope) ? raw : scope + "/" + raw;
        if (!from.name.equals(target))
            links.add(
                    new Link(
                            from.name,
                            target,
                            Relation.CONFIGURED_CONNECTION,
                            protocol,
                            port >= 1 && port <= 65535 ? port : null,
                            input));
    }

    private static void flatten(String path, Map<?, ?> map, Properties properties) {
        for (var entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || key.length() > 120) continue;
            String name = path.isEmpty() ? key : path + "." + key;
            if (entry.getValue() instanceof Map<?, ?> nested) flatten(name, nested, properties);
            else if (entry.getValue() instanceof String
                    || entry.getValue() instanceof Number
                    || entry.getValue() instanceof Boolean)
                properties.setProperty(name, entry.getValue().toString());
        }
    }

    private static Facts entity(String name, int input, Map<String, Facts> entities) {
        var facts = entities.computeIfAbsent(name, Facts::new);
        facts.inputs.add(input);
        return facts;
    }

    private static void image(Facts facts, Object value) {
        if (!(value instanceof String s) || s.length() > 200 || !IMAGE.matcher(s).matches()) return;
        facts.images.add(s);
        String name = s.substring(s.lastIndexOf('/') + 1).split("[:@]")[0];
        String technology =
                switch (name) {
                    case "postgres", "postgresql", "pgvector" -> "PostgreSQL";
                    case "mysql" -> "MySQL";
                    case "mariadb" -> "MariaDB";
                    case "mongo" -> "MongoDB";
                    case "redis" -> "Redis";
                    case "valkey" -> "Valkey";
                    case "rabbitmq" -> "RabbitMQ";
                    case "kafka", "cp-kafka" -> "Kafka";
                    case "nginx" -> "NGINX";
                    default -> null;
                };
        if (technology != null) facts.technologies.add(technology);
    }

    private static ComponentType kind(String technology) {
        return switch (technology) {
            case "PostgreSQL", "MySQL", "MariaDB", "MongoDB" -> ComponentType.DATABASE;
            case "Redis", "Valkey" -> ComponentType.CACHE;
            case "RabbitMQ", "Kafka" -> ComponentType.MESSAGE_BROKER;
            case "NGINX" -> ComponentType.LOAD_BALANCER;
            case "Spring Boot" -> ComponentType.MICROSERVICE;
            default -> ComponentType.CUSTOM;
        };
    }

    private static void composePort(Facts facts, Object value) {
        if (value instanceof Map<?, ?> m) {
            addPort(facts, m.get("target"), m.get("protocol"), PortScope.CONTAINER);
            addPort(facts, m.get("published"), m.get("protocol"), PortScope.PUBLISHED);
        } else if (value instanceof String s && s.length() <= 100) {
            String[] parts = s.split("/", -1);
            String[] ports = parts[0].split(":");
            if (ports.length > 0)
                addPort(
                        facts,
                        ports[ports.length - 1],
                        parts.length == 2 ? parts[1] : null,
                        PortScope.CONTAINER);
            if (ports.length > 1)
                addPort(
                        facts,
                        ports[ports.length - 2],
                        parts.length == 2 ? parts[1] : null,
                        PortScope.PUBLISHED);
        } else containerPort(facts, value);
    }

    private static void containerPort(Facts facts, Object value) {
        if (value instanceof String s && s.contains("/")) {
            String[] parts = s.split("/", 2);
            addPort(facts, parts[0], parts[1], PortScope.CONTAINER);
        } else addPort(facts, value, null, PortScope.CONTAINER);
    }

    private static void addPort(Facts facts, Object value, Object type, PortScope scope) {
        int n = port(value);
        String protocol = Objects.toString(type, "TCP").toUpperCase(Locale.ROOT);
        if (n >= 1 && n <= 65535 && Set.of("TCP", "UDP", "SCTP").contains(protocol))
            facts.ports.add(new Port(n, protocol, scope));
    }

    private static int port(Object value) {
        String s = Objects.toString(value, "");
        return s.matches("[0-9]{1,5}") ? Integer.parseInt(s) : -1;
    }

    private static Map<?, ?> map(Object item) {
        return item instanceof Map<?, ?> m ? m : Map.of();
    }

    private static List<?> list(Object item) {
        return item instanceof List<?> l ? l : List.of();
    }

    private static Collection<?> keysOrItems(Object item) {
        return item instanceof Map<?, ?> m ? m.keySet() : list(item);
    }

    private static String name(Object item) {
        return item instanceof String s && NAME.matcher(s).matches() ? s : null;
    }

    private static String requiredName(Object item) {
        String name = name(item);
        if (name == null) throw new IllegalArgumentException();
        return name;
    }
}
