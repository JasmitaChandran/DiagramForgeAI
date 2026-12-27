package dev.diagramforge.ai;

import dev.diagramforge.ai.Proposal.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

import java.util.*;

// The model can select only existing targets. Never send credentials, configuration or persistent
// IDs.
final class ChangePlanning {
    enum Action {
        ADD_CACHE,
        REPLACE_BROKER,
        EXTRACT_AUTH,
        RETRY_DLQ,
        REMOVE_DATABASE,
        CIRCUIT_BREAKER
    }

    record Option(
            Action action, UUID targetId, UUID peerId, String technology, String description) {}

    record Base(
            UUID architectureId,
            UUID versionId,
            long revision,
            List<Option> options,
            List<String> memory) {
        Base(UUID architectureId, UUID versionId, long revision, List<Option> options) {
            this(architectureId, versionId, revision, options, List.of());
        }

        Base recall(JsonNode graph, List<UUID> ranked, String request) {
            var accepted = new LinkedHashMap<UUID, String>();
            var related = new LinkedHashSet<UUID>(ranked);
            var targets = new HashSet<UUID>();
            for (var o : options) {
                targets.add(o.targetId);
                if (o.peerId != null) targets.add(o.peerId);
            }
            var words =
                    Arrays.stream(request.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                            .filter(s -> s.length() >= 4)
                            .toList();
            for (var d : graph.path("decisions")) {
                if (!"ACCEPTED".equals(d.path("status").asString())) continue;
                UUID id = id(d, "id");
                String text =
                        String.join(
                                " · ",
                                d.path("title").asString(),
                                d.path("decision").asString(""),
                                d.path("constraints").asString(""),
                                d.path("rationale").asString(),
                                d.path("context").asString(""));
                accepted.put(id, text.substring(0, Math.min(text.length(), 400)));
                for (var node : d.path("nodeIds"))
                    if (targets.contains(UUID.fromString(node.asString()))) related.add(id);
                if (words.stream().anyMatch(text.toLowerCase(Locale.ROOT)::contains))
                    related.add(id);
            }
            return new Base(
                    architectureId,
                    versionId,
                    revision,
                    options,
                    related.stream().map(accepted::get).filter(Objects::nonNull).limit(4).toList());
        }
    }

    record Brief(
            String requestedChange,
            Map<String, String> options,
            List<Excerpt> evidence,
            List<String> acceptedDecisions) {}

    record Selection(
            String choice, String source, String benefit, String risk, String assumption) {}

    record Plan(
            UUID architectureId,
            UUID baseVersionId,
            long baseRevision,
            String requestedChange,
            Action action,
            UUID targetId,
            UUID peerId,
            String technology,
            int retries,
            List<String> expectedBenefits,
            List<String> potentialRisks,
            List<String> newAssumptions,
            List<Source> supportingEvidence,
            String retrievalStatus,
            List<String> warnings,
            String model,
            String promptVersion,
            List<Call> calls) {}

    private static UUID id(JsonNode n, String field) {
        return UUID.fromString(n.path(field).asString());
    }

    private static String name(JsonNode n) {
        return n.path("displayName").asString();
    }

    private static boolean service(JsonNode n) {
        return Set.of(
                        "MICROSERVICE",
                        "WORKER",
                        "API_GATEWAY",
                        "AUTH_SERVICE",
                        "EXTERNAL_API",
                        "CUSTOM")
                .contains(n.path("componentType").asString());
    }

    static Base choices(
            UUID architecture, UUID version, long revision, JsonNode graph, String request) {
        String q = request.toLowerCase(Locale.ROOT);
        var nodes = new LinkedHashMap<UUID, JsonNode>();
        for (var n : graph.path("nodes")) nodes.put(id(n, "id"), n);
        var choices = new ArrayList<Option>();
        var async = new LinkedHashSet<UUID>();
        var callers = new HashMap<UUID, Set<UUID>>();
        for (var e : graph.path("edges")) {
            UUID from = id(e, "sourceNodeId"), to = id(e, "targetNodeId");
            callers.computeIfAbsent(to, k -> new HashSet<>()).add(from);
            String mode = e.path("communicationType").asString();
            if (Set.of("ASYNCHRONOUS", "EVENT_DRIVEN").contains(mode)) {
                async.add(from);
                async.add(to);
            }
            if (mode.equals("SYNCHRONOUS")
                    && !from.equals(to)
                    && service(nodes.get(from))
                    && service(nodes.get(to))
                    && !e.hasNonNull("circuitBreaker"))
                choices.add(
                        new Option(
                                Action.CIRCUIT_BREAKER,
                                from,
                                to,
                                "",
                                "Protect "
                                        + name(nodes.get(from))
                                        + " → "
                                        + name(nodes.get(to))
                                        + " with a circuit breaker"));
        }
        if (!async.isEmpty()) {
            var named =
                    async.stream()
                            .filter(n -> q.contains(name(nodes.get(n)).toLowerCase(Locale.ROOT)))
                            .toList();
            for (UUID node : named.isEmpty() ? List.of(async.iterator().next()) : named)
                choices.add(
                        new Option(
                                Action.RETRY_DLQ,
                                node,
                                null,
                                named.isEmpty() ? "ALL" : "SCOPED",
                                "Add retries and dead-letter queues to asynchronous links "
                                        + (named.isEmpty()
                                                ? "across this architecture"
                                                : "at " + name(nodes.get(node)))));
        }
        boolean anyNamed =
                nodes.values().stream().anyMatch(n -> q.contains(name(n).toLowerCase(Locale.ROOT)));
        for (var entry : nodes.entrySet()) {
            var n = entry.getValue();
            String type = n.path("componentType").asString(),
                    tech = n.path("technology").asString("");
            UUID key = entry.getKey();
            boolean named = q.contains(name(n).toLowerCase(Locale.ROOT));
            if (service(n)) {
                String cache = q.contains("redis") ? "Redis" : "Valkey";
                choices.add(
                        new Option(
                                Action.ADD_CACHE,
                                key,
                                null,
                                cache,
                                "Add " + cache + " caching to " + name(n)));
                if (type.equals("MICROSERVICE"))
                    choices.add(
                            new Option(
                                    Action.EXTRACT_AUTH,
                                    key,
                                    null,
                                    "",
                                    "Separate Authentication Service from " + name(n)));
            }
            if (q.contains("kafka")
                    && type.equals("MESSAGE_BROKER")
                    && !tech.toLowerCase(Locale.ROOT).contains("kafka"))
                choices.add(
                        new Option(
                                Action.REPLACE_BROKER,
                                key,
                                null,
                                "Kafka",
                                "Replace " + name(n) + " (" + tech + ") with Kafka"));
            if (type.equals("DATABASE")
                    && q.matches("(?s).*\\b(remove|delete|retire|eliminate|drop)\\b.*")
                    && !q.matches("(?s).*\\b(not|never|don't|without)\\b.*")
                    && (named || !anyNamed && (q.contains("database") || q.contains(" db")))) {
                int incoming = callers.getOrDefault(key, Set.of()).size();
                if (named
                        || !q.contains("shared")
                        || incoming >= 2
                        || name(n).toLowerCase(Locale.ROOT).contains("shared"))
                    choices.add(
                            new Option(
                                    Action.REMOVE_DATABASE,
                                    key,
                                    null,
                                    "",
                                    "Remove database "
                                            + name(n)
                                            + " ("
                                            + tech
                                            + ", "
                                            + incoming
                                            + " callers)"));
            }
        }
        long removals =
                choices.stream()
                        .filter(option -> option.action() == Action.REMOVE_DATABASE)
                        .count();
        if (removals > 1) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        if (choices.size() > 24)
            choices.removeIf(
                    c ->
                            !q.contains(name(nodes.get(c.targetId())).toLowerCase(Locale.ROOT))
                                    && !c.action().equals(Action.REMOVE_DATABASE)
                                    && !c.action().equals(Action.REPLACE_BROKER)
                                    && !c.technology().equals("ALL")
                                    && (c.peerId() == null
                                            || !q.contains(
                                                    name(nodes.get(c.peerId()))
                                                            .toLowerCase(Locale.ROOT))));
        if (choices.isEmpty() || choices.size() > 24)
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        return new Base(architecture, version, revision, List.copyOf(choices));
    }

    static Brief brief(Input input) {
        var choices = new LinkedHashMap<String, String>();
        for (var item : input.context().base().options())
            choices.put("C" + (choices.size() + 1), item.action() + " · " + item.description());
        return new Brief(
                input.prompt(),
                choices,
                input.context().sources().stream().map(Excerpt::of).toList(),
                input.context().base().memory());
    }

    // An explicit abstention is a valid response. Do not retry it as malformed JSON.
    static final class NoMatchingChange extends RuntimeException {}

    static Plan validate(Input input, Selection pick, String model, List<Call> calls) {
        if ("C0".equals(pick.choice())) throw new NoMatchingChange();
        var context = input.context();
        var base = context.base();
        int choice = 0;
        for (int i = 1; i <= base.options().size(); i++)
            if (("C" + i).equals(pick.choice())) choice = i;
        if (choice == 0)
            throw new PromptSchema.Invalid("Choose only an applicable option or C0 if unclear.");
        var selected = base.options().get(choice - 1);
        var sources = new LinkedHashSet<Source>();
        if (!pick.source().isEmpty()) sources.add(context.resolve(pick.source()));
        var policy = Grounding.inspect(context, input.prompt());
        int retries = 3;
        var warnings = new ArrayList<String>();
        if (selected.action() == Action.RETRY_DLQ) {
            sources.addAll(policy.messaging());
            warnings.addAll(policy.warnings());
            if (policy.retry() != null) retries = policy.retry().get("maxAttempts") - 1;
            var requested = Grounding.retryCount(input.prompt());
            if (requested != null) retries = requested;
            if (retries < 1 || retries > 9)
                throw new PromptSchema.Invalid("Retries must be between one and nine");
        }
        if (selected.action() == Action.REPLACE_BROKER
                && context.sources().stream()
                        .anyMatch(
                                s ->
                                        s.excerpt()
                                                .matches(
                                                        "(?is).*\\b(must|shall|required"
                                                                + " to)\\s+use\\s+rabbitmq\\b.*")))
            warnings.add("CONFLICTING_BROKER_REQUIREMENTS");
        return new Plan(
                base.architectureId(),
                base.versionId(),
                base.revision(),
                input.prompt(),
                selected.action(),
                selected.targetId(),
                selected.peerId(),
                selected.technology(),
                retries,
                List.of(pick.benefit()),
                List.of(pick.risk()),
                List.of(pick.assumption()),
                List.copyOf(sources),
                context.status(),
                List.copyOf(warnings),
                model,
                base.memory() != null && !base.memory().isEmpty() ? "v5" : "v3",
                List.copyOf(calls));
    }
}
