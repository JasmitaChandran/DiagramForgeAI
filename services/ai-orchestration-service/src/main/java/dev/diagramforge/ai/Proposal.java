package dev.diagramforge.ai;

import static dev.diagramforge.ai.DraftIssue.Code.*;

import dev.diagramforge.ai.PromptSchema.Invalid;

import java.util.*;

record Proposal(
        int schemaVersion,
        String promptVersion,
        String model,
        int contextWindow,
        Style style,
        String name,
        String summary,
        Requirements requirements,
        Context context,
        List<String> assumptions,
        List<String> risks,
        Graph graph,
        List<String> warnings,
        List<Call> calls) {
    enum Style {
        AUTO,
        MICROSERVICES,
        MONOLITH,
        MODULAR_MONOLITH,
        EVENT_DRIVEN,
        LAYERED,
        HEXAGONAL,
        SERVERLESS
    }

    record Source(
            String key,
            UUID documentId,
            String documentRevision,
            String chunkId,
            String title,
            String excerpt,
            String filename,
            Integer page,
            String section,
            double score) {
        Source(
                String key,
                UUID documentId,
                String documentRevision,
                String chunkId,
                String title,
                String excerpt) {
            this(key, documentId, documentRevision, chunkId, title, excerpt, null, null, null, 0);
        }

        Reference reference() {
            return new Reference(UUID.randomUUID(), documentId, documentRevision, chunkId);
        }
    }

    record ReviewTarget(
            UUID architectureId,
            long revision,
            List<UUID> brokers,
            int asyncLinks,
            Map<String, Integer> retry) {}

    record Context(
            String status,
            List<Source> sources,
            String mode,
            Long latencyMs,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    ReviewTarget target,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    ChangePlanning.Base base,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    FindingExplanation.Source assessment,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    DecisionDraft.Target decision) {
        Context(
                String status,
                List<Source> sources,
                String mode,
                Long latencyMs,
                ReviewTarget target,
                ChangePlanning.Base base,
                FindingExplanation.Source assessment) {
            this(status, sources, mode, latencyMs, target, base, assessment, null);
        }

        Context(
                String status,
                List<Source> sources,
                String mode,
                Long latencyMs,
                ReviewTarget target,
                ChangePlanning.Base base) {
            this(status, sources, mode, latencyMs, target, base, null);
        }

        Context(
                String status,
                List<Source> sources,
                String mode,
                Long latencyMs,
                ReviewTarget target) {
            this(status, sources, mode, latencyMs, target, null);
        }

        Context(String status, List<Source> sources, String mode, Long latencyMs) {
            this(status, sources, mode, latencyMs, null);
        }

        Context(String status, List<Source> sources) {
            this(status, sources, null, null);
        }

        Source resolve(String key) {
            return resolve(key, "$.source");
        }

        Source resolve(String key, String path) {
            return sources.stream()
                    .filter(s -> s.key.equals(key))
                    .findFirst()
                    .orElseThrow(
                            () ->
                                    new Invalid(
                                            UNKNOWN_CITATION,
                                            path,
                                            "The citation was not retrieved for this request. Use"
                                                + " only supplied source keys."));
        }

        static Context empty(String status) {
            return new Context(status, List.of());
        }
    }

    record Input(String prompt, Style style, Context context) {}

    record Call(
            String stage, int attempt, Integer inputTokens, Integer outputTokens, long latencyMs) {}

    record Requirements(List<String> functional, List<String> nonFunctional) {}

    record Classification(List<String> labels) {
        // Extract text by position, so even a small model can never invent a requirement.
        static List<String> split(String user) {
            return Arrays.asList(
                    user.split(
                            "(?i)(?<=[.!?;]) +| +(?=using |with at least |must |should |and must )",
                            32));
        }

        Requirements extract(List<String> clauses) {
            if (labels.size() != clauses.size())
                throw new Invalid(
                        LABEL_COUNT,
                        "$.labels",
                        "Return exactly " + clauses.size() + " labels in the original order.");
            var functional = new ArrayList<String>();
            var constraints = new ArrayList<String>();
            for (int i = 0; i < labels.size(); i++) {
                if (!labels.get(i).equals("NON_FUNCTIONAL")) functional.add(clauses.get(i));
                if (!labels.get(i).equals("FUNCTIONAL")) constraints.add(clauses.get(i));
            }
            return new Requirements(functional, constraints);
        }
    }

    record Excerpt(String key, String excerpt) {
        static Excerpt of(Source source) {
            return new Excerpt(source.key, source.excerpt);
        }
    }

    record Brief(Style style, Requirements userRequirements, List<Excerpt> documentExcerpts) {}

    record Modification(
            String request,
            long baseRevision,
            int brokerCount,
            int asynchronousLinks,
            Integer retriesAfterInitialAttempt,
            List<Excerpt> documentExcerpts) {}

    // The model selects a risk. Only server-owned copy can describe or quantify its implications.
    enum DeliveryRisk {
        DUPLICATE_DELIVERY(
                "Record a stable message ID and make the consumer idempotent.",
                "A retry after a lost acknowledgement can deliver the same notification twice."),
        RETRY_STORM(
                "Use bounded exponential backoff with jitter on transient failures.",
                "Simultaneous retries can overload a recovering delivery provider."),
        DELAYED_DELIVERY(
                "Monitor queue age and expire notifications that are no longer relevant.",
                "A growing backlog can delay time-sensitive notifications."),
        EXHAUSTED_RETRIES(
                "Route undeliverable messages to a monitored dead-letter queue.",
                "A persistent failure can exhaust the delivery attempts and leave a message"
                        + " undelivered.");

        final String recommendation;
        final String risk;

        DeliveryRisk(String recommendation, String risk) {
            this.recommendation = recommendation;
            this.risk = risk;
        }
    }

    record Advice(String source, DeliveryRisk risk) {}

    record Review(
            ReviewTarget target,
            Reference evidence,
            String recommendation,
            String risk,
            String promptVersion,
            String model,
            List<Call> calls) {}

    // Only these semantic fields cross the model boundary. The application owns IDs and policy.
    record Component(
            String key,
            String name,
            String type,
            String technology,
            String responsibility,
            String source) {}

    record Link(String from, String to, String protocol, String communication) {}

    record Choice(String title, String rationale, String source) {}

    record Design(
            String name,
            Style style,
            String summary,
            List<Component> nodes,
            List<Link> edges,
            List<Choice> decisions,
            List<String> assumptions,
            List<String> risks) {}

    record Reference(UUID id, UUID documentId, String documentRevision, String chunkId) {}

    record Node(
            UUID id,
            String displayName,
            String componentType,
            String technology,
            List<String> responsibilities,
            Map<String, Integer> position,
            Map<String, Integer> dimensions,
            List<Reference> evidenceReferences,
            Map<String, String> configuration) {}

    record Edge(
            UUID id,
            UUID sourceNodeId,
            UUID targetNodeId,
            String protocol,
            String communicationType,
            String dependencyType,
            String failureBehavior,
            String criticality,
            Map<String, Integer> retryPolicy) {}

    record Decision(
            UUID id,
            String title,
            String rationale,
            String status,
            List<UUID> nodeIds,
            List<Reference> evidenceReferences) {}

    record Graph(
            List<Node> nodes,
            List<Edge> edges,
            List<Decision> decisions,
            List<Object> groups,
            List<Object> proposals,
            Map<String, Object> canvas) {
        Map<String, Object> projection() {
            return Map.of(
                    "nodes",
                    nodes.stream().map(Node::id).toList(),
                    "edges",
                    edges.stream()
                            .map(e -> Map.of("from", e.sourceNodeId(), "to", e.targetNodeId()))
                            .toList());
        }
    }

    record Validated(Design design, Graph graph, List<String> warnings) {}

    static Validated validateAndMap(Design design, Input input) {
        if (input.style != Style.AUTO && input.style != design.style)
            throw new Invalid(STYLE_MISMATCH, "$.style", "Use the requested architecture style.");
        var policy = Grounding.inspect(input.context, input.prompt);
        var names = new HashSet<String>();
        var ids = new LinkedHashMap<String, UUID>();
        var nodes = new ArrayList<Node>();
        var edges = new ArrayList<Edge>();
        var adjacency = new LinkedHashMap<String, Set<String>>();
        for (var item : design.nodes) {
            String path = "$.nodes[" + nodes.size() + "]";
            if (!names.add(item.name.strip().toLowerCase(Locale.ROOT)))
                throw new Invalid(
                        DUPLICATE_NAME,
                        path + ".name",
                        "Two components have the same name. Give each a distinct name.");
            UUID id = UUID.randomUUID();
            if (!item.key.matches("[a-zA-Z0-9_.-]{1,40}"))
                throw new Invalid(
                        INVALID_KEY,
                        path + ".key",
                        "Use a short ASCII component key without spaces.");
            if (ids.putIfAbsent(item.key, id) != null)
                throw new Invalid(
                        DUPLICATE_KEY,
                        path + ".key",
                        "Two components share a key. Use distinct keys and update the links.");
            adjacency.put(item.key, new HashSet<>());
            List<Reference> references = policy.references(item, path + ".source");
            int i = nodes.size();
            nodes.add(
                    new Node(
                            id,
                            item.name,
                            item.type,
                            item.technology,
                            List.of(item.responsibility),
                            Map.of("x", (i % 4) * 300, "y", (i / 4) * 160),
                            Map.of("width", 224, "height", 76),
                            references,
                            policy.labels(item)));
        }
        var brokers =
                nodes.stream()
                        .filter(n -> n.componentType.equals("MESSAGE_BROKER"))
                        .map(Node::id)
                        .toList();
        var unique = new HashSet<Link>();
        for (var edge : design.edges) {
            String path = "$.edges[" + edges.size() + "]";
            if (!ids.containsKey(edge.from) || !ids.containsKey(edge.to))
                throw new Invalid(
                        MISSING_ENDPOINT,
                        path + (!ids.containsKey(edge.from) ? ".from" : ".to"),
                        "A connection refers to a missing component. Use an existing component"
                            + " key.");
            if (edge.from.equals(edge.to))
                throw new Invalid(
                        SELF_LINK,
                        path,
                        "A connection links a component to itself. Use distinct endpoints.");
            if (!unique.add(edge))
                throw new Invalid(
                        DUPLICATE_LINK,
                        path,
                        "The same connection appears twice. Include it only once.");
            adjacency.get(edge.from).add(edge.to);
            adjacency.get(edge.to).add(edge.from);
            boolean async = Set.of("ASYNCHRONOUS", "EVENT_DRIVEN").contains(edge.communication);
            edges.add(
                    new Edge(
                            UUID.randomUUID(),
                            ids.get(edge.from),
                            ids.get(edge.to),
                            edge.protocol,
                            edge.communication,
                            "REQUIRED",
                            async ? "DEAD_LETTER" : "FAIL_FAST",
                            "MEDIUM",
                            async
                                            && (brokers.contains(ids.get(edge.from))
                                                    || brokers.contains(ids.get(edge.to)))
                                    ? policy.retry()
                                    : null));
        }
        // Mirror the architecture service's weak connectivity check without blocking review.
        var seen = new HashSet<String>();
        var pending = new ArrayDeque<String>();
        pending.add(ids.keySet().iterator().next());
        while (!pending.isEmpty()) {
            String node = pending.remove();
            if (seen.add(node)) pending.addAll(adjacency.get(node));
        }
        var warnings = new ArrayList<>(policy.warnings());
        if (seen.size() != ids.size()) warnings.add("DISCONNECTED_COMPONENTS");
        var decisions = new ArrayList<Decision>();
        for (var choice : design.decisions) {
            var refs =
                    choice.source == null || choice.source.isEmpty()
                            ? List.<Reference>of()
                            : List.of(
                                    input.context
                                            .resolve(
                                                    choice.source,
                                                    "$.decisions[" + decisions.size() + "].source")
                                            .reference());
            decisions.add(
                    new Decision(
                            UUID.randomUUID(),
                            choice.title,
                            choice.rationale,
                            "PROPOSED",
                            List.of(),
                            refs));
        }
        if (!policy.messaging().isEmpty()) {
            if (edges.stream()
                    .noneMatch(
                            e ->
                                    Set.of("ASYNCHRONOUS", "EVENT_DRIVEN")
                                                    .contains(e.communicationType)
                                            && (brokers.contains(e.sourceNodeId)
                                                    || brokers.contains(e.targetNodeId))))
                throw new Invalid(
                        MISSING_ASYNC_LINK,
                        "$.edges",
                        "The documents require an asynchronous connection to or from a message"
                            + " broker.");
            decisions.add(policy.decision(brokers));
        }
        var graph =
                new Graph(
                        nodes,
                        edges,
                        decisions,
                        List.of(),
                        List.of(),
                        Map.of("viewport", Map.of("x", 0, "y", 0), "zoom", 1, "layout", "MANUAL"));
        if (PromptSchema.JSON.writeValueAsBytes(graph).length > 120 * 1024)
            throw new Invalid(GRAPH_SIZE, "$", "The graph exceeds 120 KiB. Reduce its size.");
        return new Validated(design, graph, warnings);
    }
}
