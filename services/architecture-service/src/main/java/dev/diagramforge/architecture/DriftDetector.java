package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.*;
import static dev.diagramforge.architecture.ArchitectureNode.*;
import static dev.diagramforge.architecture.ConfigurationReader.*;
import static dev.diagramforge.architecture.DriftDetector.Classification.*;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
class DriftDetector {
    enum Classification {
        CONFIRMED_MISMATCH,
        POSSIBLE_MISMATCH,
        UNVERIFIABLE,
        MATCH
    }

    enum Kind {
        MISSING_SERVICE,
        ADDITIONAL_SERVICE,
        SERVICE_MAPPING,
        TECHNOLOGY,
        PORT,
        LISTENER_PROTOCOL,
        COMMUNICATION,
        DEPENDENCY
    }

    record Finding(
            UUID id,
            Classification classification,
            Kind kind,
            UUID nodeId,
            UUID edgeId,
            String entity,
            String expected,
            String observed,
            String explanation,
            boolean actionable) {}

    record Report(
            UUID versionId,
            Observation observed,
            Map<UUID, String> mapping,
            List<Finding> findings) {}

    private final ObjectMapper json;

    DriftDetector(ObjectMapper json) {
        this.json = json;
    }

    Report compare(
            ArchitectureVersion version,
            Observation observed,
            Map<UUID, String> manual,
            boolean completeInventory) {
        var graph = version.graph();
        var mapping = mapping(graph, observed, manual);
        var reverse = new HashMap<String, UUID>();
        mapping.forEach((id, name) -> reverse.put(name, id));
        var findings = new ArrayList<Finding>();
        boolean inventory = observed.services().values().stream().anyMatch(Service::inventory);
        for (var node : graph.nodes()) {
            var name = mapping.get(node.id());
            if (name == null) {
                boolean deployed =
                        node.componentType() != ComponentType.CLIENT
                                && node.componentType() != ComponentType.EXTERNAL_API;
                boolean ambiguous = hasCandidate(node, observed);
                var classification =
                        !inventory || !deployed || ambiguous
                                ? UNVERIFIABLE
                                : completeInventory ? CONFIRMED_MISMATCH : POSSIBLE_MISMATCH;
                add(
                        findings,
                        classification,
                        Kind.MISSING_SERVICE,
                        node.id(),
                        null,
                        null,
                        node.displayName(),
                        null,
                        ambiguous
                                ? "Name candidates are ambiguous or already mapped. Choose a manual"
                                        + " mapping."
                                : "No entity could be mapped to this component in the supplied"
                                        + " files.",
                        false);
                continue;
            }
            var service = observed.services().get(name);
            add(
                    findings,
                    MATCH,
                    Kind.SERVICE_MAPPING,
                    node.id(),
                    null,
                    name,
                    node.displayName(),
                    name,
                    "Mapped intended component to a configuration entity.",
                    false);
            technology(findings, node, service);
            ports(findings, node, service);
        }
        for (var service : observed.services().values())
            if (!reverse.containsKey(service.name())) {
                boolean candidate =
                        graph.nodes().stream()
                                .anyMatch(
                                        n ->
                                                normalized(n.displayName())
                                                        .equals(normalized(service.name())));
                add(
                        findings,
                        candidate
                                ? UNVERIFIABLE
                                : service.inventory() ? POSSIBLE_MISMATCH : UNVERIFIABLE,
                        Kind.ADDITIONAL_SERVICE,
                        null,
                        null,
                        service.name(),
                        null,
                        service.name(),
                        candidate
                                ? "Possible name match needs review."
                                : "This configuration entity has no mapped component.",
                        !candidate && service.inventory());
            }
        var byDirection = new LinkedHashMap<List<UUID>, List<Link>>();
        for (var link : observed.links()) {
            UUID from = reverse.get(link.from()), to = reverse.get(link.to());
            if (from != null && to != null)
                byDirection
                        .computeIfAbsent(List.of(from, to), ignored -> new ArrayList<>())
                        .add(link);
            else if (!observed.services().containsKey(link.to()))
                add(
                        findings,
                        UNVERIFIABLE,
                        Kind.DEPENDENCY,
                        from,
                        null,
                        link.to(),
                        null,
                        link.protocol(),
                        "A declared dependency target is missing from the supplied configuration.",
                        false);
        }
        for (var edge : graph.edges()) {
            var links =
                    byDirection.getOrDefault(
                            List.of(edge.sourceNodeId(), edge.targetNodeId()), List.of());
            var protocols = protocols(links);
            var classification =
                    protocols.isEmpty()
                            ? UNVERIFIABLE
                            : protocols.stream().anyMatch(p -> compatible(edge.protocol(), p))
                                    ? MATCH
                                    : protocols.size() == 1 && uniqueEdge(graph, edge)
                                            ? CONFIRMED_MISMATCH
                                            : POSSIBLE_MISMATCH;
            add(
                    findings,
                    classification,
                    Kind.COMMUNICATION,
                    edge.sourceNodeId(),
                    edge.id(),
                    mapping.get(edge.targetNodeId()),
                    edge.protocol(),
                    String.join(", ", protocols),
                    protocols.isEmpty()
                            ? "The files do not establish a configured communication protocol for"
                                    + " this directed link."
                            : "Compared configured client protocols for this direction. Startup"
                                    + " order supplies no protocol evidence.",
                    classification == CONFIRMED_MISMATCH);
        }
        byDirection.forEach(
                (pair, links) -> {
                    if (graph.edges().stream()
                            .anyMatch(
                                    e ->
                                            e.sourceNodeId().equals(pair.getFirst())
                                                    && e.targetNodeId().equals(pair.getLast())))
                        return;
                    var protocols = protocols(links);
                    add(
                            findings,
                            POSSIBLE_MISMATCH,
                            Kind.DEPENDENCY,
                            pair.getFirst(),
                            pair.getLast(),
                            mapping.get(pair.getLast()),
                            null,
                            String.join(", ", protocols),
                            protocols.isEmpty()
                                    ? "Declared startup order may warrant review. It does not"
                                            + " establish a network call."
                                    : "A client connection is configured and has no matching"
                                            + " intended edge.",
                            protocols.size() == 1 && !pair.getFirst().equals(pair.getLast()));
                });
        return new Report(
                version.id(),
                observed,
                Collections.unmodifiableMap(mapping),
                List.copyOf(findings));
    }

    private static boolean uniqueEdge(ArchitectureGraph g, ArchitectureEdge edge) {
        return g.edges().stream()
                        .filter(
                                e ->
                                        e.sourceNodeId().equals(edge.sourceNodeId())
                                                && e.targetNodeId().equals(edge.targetNodeId()))
                        .count()
                == 1;
    }

    private static List<String> protocols(List<Link> links) {
        return links.stream()
                .map(Link::protocol)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    private static String normalized(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/]", "");
    }

    private static boolean compatible(String a, String b) {
        if (a.equalsIgnoreCase(b)) return true;
        return "HTTP".equalsIgnoreCase(b)
                        && Set.of("rest", "http1", "http2").contains(normalized(a))
                || "SQL".equalsIgnoreCase(b) && normalized(a).equals("jdbc")
                || "RESP".equalsIgnoreCase(b) && normalized(a).equals("redis");
    }

    private static boolean hasCandidate(ArchitectureNode n, Observation observed) {
        return observed.services().keySet().stream()
                .anyMatch(name -> normalized(n.displayName()).equals(normalized(name)));
    }

    private static Map<UUID, String> mapping(
            ArchitectureGraph g, Observation observed, Map<UUID, String> manual) {
        var assigned = new HashSet<String>();
        var map = new LinkedHashMap<UUID, String>();
        manual.forEach(
                (id, name) -> {
                    if (!observed.services().containsKey(name)
                            || !assigned.add(name)
                            || g.nodes().stream().noneMatch(n -> n.id().equals(id)))
                        throw GraphErrors.invalid("INVALID_ENTITY_MAPPING");
                    map.put(id, name);
                });
        for (var node : g.nodes()) {
            if (map.containsKey(node.id())) continue;
            var candidates =
                    observed.services().keySet().stream()
                            .filter(
                                    name ->
                                            !assigned.contains(name)
                                                    && normalized(node.displayName())
                                                            .equals(normalized(name)))
                            .toList();
            if (candidates.size() == 1
                    && g.nodes().stream()
                                    .filter(
                                            n ->
                                                    normalized(n.displayName())
                                                            .equals(normalized(node.displayName())))
                                    .count()
                            == 1) {
                map.put(node.id(), candidates.getFirst());
                assigned.add(candidates.getFirst());
            }
        }
        return map;
    }

    private static void technology(List<Finding> findings, ArchitectureNode n, Service s) {
        String expected = n.technology();
        var known = s.technologies();
        var status =
                expected == null || expected.isBlank() || known.isEmpty()
                        ? UNVERIFIABLE
                        : known.stream().anyMatch(t -> normalized(t).equals(normalized(expected)))
                                ? MATCH
                                : known.size() == 1 && comparableTechnology(n, s)
                                        ? CONFIRMED_MISMATCH
                                        : POSSIBLE_MISMATCH;
        add(
                findings,
                status,
                Kind.TECHNOLOGY,
                n.id(),
                null,
                s.name(),
                expected,
                String.join(", ", known),
                "Technology is inferred from a recognized image name or the Spring configuration"
                        + " format.",
                status == CONFIRMED_MISMATCH);
    }

    private static boolean comparableTechnology(ArchitectureNode n, Service s) {
        var known =
                switch (s.type()) {
                    case DATABASE -> Set.of("postgresql", "mysql", "mariadb", "mongodb");
                    case CACHE -> Set.of("redis", "valkey");
                    case MESSAGE_BROKER -> Set.of("rabbitmq", "kafka");
                    default -> Set.<String>of();
                };
        return known.contains(normalized(n.technology()))
                && n.componentType() == s.type()
                && Set.of(ComponentType.DATABASE, ComponentType.CACHE, ComponentType.MESSAGE_BROKER)
                        .contains(s.type());
    }

    private static void ports(List<Finding> findings, ArchitectureNode n, Service s) {
        var config = Objects.requireNonNullElse(n.configuration(), Map.<String, String>of());
        var expected = config.get("port");
        var actual =
                s.ports().stream()
                        .filter(p -> p.scope() != PortScope.PUBLISHED)
                        .map(Port::number)
                        .distinct()
                        .sorted()
                        .toList();
        var status =
                expected == null || !expected.matches("[0-9]{1,5}") || actual.isEmpty()
                        ? UNVERIFIABLE
                        : actual.contains(Integer.parseInt(expected))
                                ? MATCH
                                : actual.size() == 1 ? CONFIRMED_MISMATCH : POSSIBLE_MISMATCH;
        add(
                findings,
                status,
                Kind.PORT,
                n.id(),
                null,
                s.name(),
                expected != null && expected.matches("[0-9]{1,5}") ? expected : null,
                actual.stream()
                        .map(Object::toString)
                        .collect(java.util.stream.Collectors.joining(", ")),
                "Compared the intended configuration.port with literal service and container ports."
                        + " Host publications are listed separately.",
                status == CONFIRMED_MISMATCH);
        String protocol = config.get("protocol");
        if (protocol != null || !s.protocols().isEmpty()) {
            var protocols = s.protocols();
            var result =
                    protocol == null || protocols.isEmpty()
                            ? UNVERIFIABLE
                            : protocols.stream().anyMatch(p -> compatible(protocol, p))
                                    ? MATCH
                                    : protocols.size() == 1
                                            ? CONFIRMED_MISMATCH
                                            : POSSIBLE_MISMATCH;
            add(
                    findings,
                    result,
                    Kind.LISTENER_PROTOCOL,
                    n.id(),
                    null,
                    s.name(),
                    protocol,
                    String.join(", ", protocols),
                    "Compared the intended configuration.protocol with API or application listener"
                            + " declarations.",
                    result == CONFIRMED_MISMATCH);
        }
    }

    private static void add(
            List<Finding> findings,
            Classification status,
            Kind kind,
            UUID node,
            UUID edge,
            String entity,
            String expected,
            String observed,
            String explanation,
            boolean actionable) {
        String key = kind + "|" + node + "|" + edge + "|" + entity + "|" + observed;
        UUID id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        if (findings.stream().noneMatch(f -> id.equals(f.id())))
            findings.add(
                    new Finding(
                            id,
                            status,
                            kind,
                            node,
                            edge,
                            entity,
                            expected,
                            observed,
                            explanation,
                            actionable));
    }

    ArchitectureGraph propose(ArchitectureGraph base, Report report, List<UUID> selection) {
        var selected = new HashSet<>(selection);
        if (selected.size() != selection.size() || selected.isEmpty())
            throw GraphErrors.invalid("INVALID_DRIFT_SELECTION");
        var nodes = new ArrayList<>(base.nodes());
        var edges = new ArrayList<>(base.edges());
        for (var finding : report.findings()) {
            if (!selected.remove(finding.id())) continue;
            if (!finding.actionable()) throw GraphErrors.invalid("DRIFT_FINDING_NOT_ACTIONABLE");
            switch (finding.kind()) {
                case ADDITIONAL_SERVICE -> {
                    var service = report.observed().services().get(finding.entity());
                    var c = new LinkedHashMap<String, String>();
                    if (service.images().size() == 1) c.put("image", service.images().getFirst());
                    int i = nodes.size();
                    nodes.add(
                            new ArchitectureNode(
                                    UUID.randomUUID(),
                                    service.name(),
                                    service.type(),
                                    service.technologies().size() == 1
                                            ? service.technologies().getFirst()
                                            : null,
                                    "Declared in uploaded configuration",
                                    new Position(80d + 250 * (i % 6), 80d + 120 * (i / 6)),
                                    new Dimensions(200d, 72d),
                                    null,
                                    null,
                                    c,
                                    null,
                                    null,
                                    null));
                }
                case TECHNOLOGY, PORT, LISTENER_PROTOCOL -> reviseNode(nodes, finding);
                case COMMUNICATION -> {
                    int i = position(edges, finding.edgeId());
                    ObjectNode edge = json.valueToTree(edges.get(i));
                    edge.put("protocol", finding.observed());
                    edges.set(i, json.treeToValue(edge, ArchitectureEdge.class));
                }
                case DEPENDENCY ->
                        edges.add(
                                new ArchitectureEdge(
                                        UUID.randomUUID(),
                                        finding.nodeId(),
                                        finding.edgeId(),
                                        finding.observed(),
                                        switch (finding.observed()) {
                                            case "SQL" -> CommunicationType.DATABASE_ACCESS;
                                            case "RESP" -> CommunicationType.CACHE_ACCESS;
                                            default -> CommunicationType.ASYNCHRONOUS;
                                        },
                                        DependencyType.OPTIONAL,
                                        "Review runtime dependency, delivery semantics and"
                                                + " criticality.",
                                        null,
                                        null,
                                        FailureBehavior.DEGRADE,
                                        Criticality.LOW));
                default -> throw GraphErrors.invalid("DRIFT_FINDING_NOT_ACTIONABLE");
            }
        }
        if (!selected.isEmpty()) throw GraphErrors.invalid("INVALID_DRIFT_SELECTION");
        return base.withNodes(nodes).withEdges(edges);
    }

    private void reviseNode(List<ArchitectureNode> nodes, Finding finding) {
        int i = position(nodes, finding.nodeId());
        var node = nodes.get(i);
        ObjectNode changed = json.valueToTree(node);
        if (finding.kind() == Kind.TECHNOLOGY) changed.put("technology", finding.observed());
        else {
            var config =
                    new LinkedHashMap<>(
                            Objects.requireNonNullElse(
                                    node.configuration(), Map.<String, String>of()));
            config.put(finding.kind() == Kind.PORT ? "port" : "protocol", finding.observed());
            changed.set("configuration", json.valueToTree(config));
        }
        nodes.set(i, json.treeToValue(changed, ArchitectureNode.class));
    }

    private static int position(List<? extends ArchitectureGraph.Element> elements, UUID id) {
        for (int i = 0; i < elements.size(); i++) if (elements.get(i).id().equals(id)) return i;
        throw GraphErrors.invalid("MISSING_DRIFT_TARGET");
    }
}
