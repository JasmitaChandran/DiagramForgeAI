package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.*;
import static dev.diagramforge.architecture.ArchitectureNode.*;
import static dev.diagramforge.architecture.GraphPatch.*;
import static dev.diagramforge.architecture.GraphPatch.Type.*;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/**
 * Expand a validated intent against the authoritative version. Only this service assigns element
 * IDs.
 */
@Component
class PatchCompiler {
    private final ObjectMapper json;

    PatchCompiler(ObjectMapper json) {
        this.json = json;
    }

    GraphPatch compile(UUID proposalId, Plan plan, ArchitectureGraph graph) {
        var changes = new ArrayList<Operation>();
        var target =
                graph.nodes().stream()
                        .filter(n -> n.id().equals(plan.targetId()))
                        .findFirst()
                        .orElseThrow(() -> invalid("MISSING_TARGET"));
        UUID id = target.id();
        var scope = new LinkedHashSet<UUID>();
        scope.add(id);
        String title;
        switch (plan.action()) {
            case ADD_CACHE, EXTRACT_AUTH -> {
                boolean cache = plan.action() == Action.ADD_CACHE;
                if (!Set.of(
                                        ComponentType.MICROSERVICE,
                                        ComponentType.API_GATEWAY,
                                        ComponentType.WORKER,
                                        ComponentType.CUSTOM,
                                        ComponentType.AUTH_SERVICE,
                                        ComponentType.EXTERNAL_API)
                                .contains(target.componentType())
                        || !cache && target.componentType() != ComponentType.MICROSERVICE)
                    throw invalid("INVALID_SERVICE_TARGET");
                String tech = cache ? plan.technology() : "";
                if (cache && !Set.of("Redis", "Valkey").contains(tech))
                    throw invalid("INVALID_CACHE");
                String name =
                        cache
                                ? shorten(target.displayName(), 100) + " Cache"
                                : "Authentication Service";
                ComponentType kind = cache ? ComponentType.CACHE : ComponentType.AUTH_SERVICE;
                var dependencies = new HashSet<UUID>();
                for (var edge : graph.edges())
                    if (edge.sourceNodeId().equals(id)) dependencies.add(edge.targetNodeId());
                if (graph.nodes().stream()
                        .anyMatch(
                                n ->
                                        n.displayName().equalsIgnoreCase(name)
                                                || n.componentType() == kind
                                                        && dependencies.contains(n.id())))
                    throw invalid("DEPENDENCY_ALREADY_EXISTS");
                UUID added = UUID.randomUUID();
                scope.add(added);
                var duties = new ArrayList<String>();
                if (cache) duties.add("Cache repeat reads for " + target.displayName());
                else {
                    var keep = new ArrayList<String>();
                    for (String duty :
                            Objects.requireNonNullElse(
                                    target.responsibilities(), List.<String>of())) {
                        if (duty.matches(
                                "(?is).*\\b(authenticat\\w*|login|sign.in|credentials?|tokens?)\\b.*"))
                            duties.add(duty);
                        else keep.add(duty);
                    }
                    if (duties.isEmpty()) duties.add("Authenticate users and verify credentials");
                    if (keep.size() >= 24) throw invalid("RESPONSIBILITY_LIMIT");
                    keep.add("Delegate authentication to Authentication Service");
                    changes.add(
                            op(
                                    UPDATE_NODE,
                                    id,
                                    Map.of("responsibilities", keep),
                                    "Delegate authentication from " + target.displayName()));
                }
                var node =
                        new ArchitectureNode(
                                added,
                                name,
                                kind,
                                tech,
                                null,
                                position(graph, target),
                                new Dimensions(210d, 76d),
                                duties,
                                null,
                                Map.of("technologyBasis", "AI_RECOMMENDATION"),
                                plan.references(),
                                null,
                                null);
                changes.add(
                        op(
                                ADD_NODE,
                                added,
                                node,
                                cache
                                        ? "Add a " + tech + " cache for " + target.displayName()
                                        : "Isolate credential verification in " + name));
                var link =
                        new ArchitectureEdge(
                                UUID.randomUUID(),
                                id,
                                added,
                                cache ? "RESP" : "HTTPS",
                                cache
                                        ? CommunicationType.CACHE_ACCESS
                                        : CommunicationType.SYNCHRONOUS,
                                cache ? DependencyType.OPTIONAL : DependencyType.REQUIRED,
                                null,
                                cache ? 300 : 2000,
                                null,
                                cache ? FailureBehavior.FALLBACK : FailureBehavior.FAIL_FAST,
                                cache ? Criticality.MEDIUM : Criticality.HIGH);
                changes.add(
                        op(
                                ADD_EDGE,
                                link.id(),
                                link,
                                target.displayName() + " → " + name + " over " + link.protocol()));
                title = cache ? "Cache reads with " + tech : "Separate authentication";
            }
            case REPLACE_BROKER -> {
                if (target.componentType() != ComponentType.MESSAGE_BROKER
                        || !"Kafka".equals(plan.technology())
                        || "Kafka".equalsIgnoreCase(target.technology()))
                    throw invalid("INVALID_BROKER");
                var config =
                        new LinkedHashMap<>(
                                Objects.requireNonNullElse(
                                        target.configuration(), Map.<String, String>of()));
                config.put("technologyBasis", "AI_RECOMMENDATION");
                var refs =
                        new ArrayList<>(
                                Objects.requireNonNullElse(
                                        target.evidenceReferences(), List.<EvidenceReference>of()));
                for (var ref : plan.references())
                    if (refs.stream().noneMatch(r -> r.chunkId().equals(ref.chunkId())))
                        refs.add(ref);
                var fields = new LinkedHashMap<String, Object>();
                fields.put("technology", "Kafka");
                fields.put("configuration", config);
                if (!refs.isEmpty()) fields.put("evidenceReferences", refs);
                String name = target.displayName().replaceAll("(?i)rabbitmq", "Kafka");
                if (!name.equals(target.displayName())) fields.put("displayName", name);
                changes.add(
                        op(
                                UPDATE_NODE,
                                id,
                                fields,
                                "Switch "
                                        + target.displayName()
                                        + " to Kafka and retain its identifier"));
                for (var edge : graph.edges())
                    if (touches(edge, id) && !"Kafka".equals(edge.protocol())) {
                        changes.add(
                                op(
                                        UPDATE_EDGE,
                                        edge.id(),
                                        Map.of("protocol", "Kafka"),
                                        "Migrate " + edge.protocol() + " client to Kafka"));
                    }
                title = "Use Kafka for message delivery";
            }
            case RETRY_DLQ -> {
                scope.clear();
                for (var edge : graph.edges())
                    if ((touches(edge, id) || plan.technology().equals("ALL"))
                            && (edge.communicationType() == CommunicationType.EVENT_DRIVEN
                                    || edge.communicationType()
                                            == CommunicationType.ASYNCHRONOUS)) {
                        var queue =
                                edge.deadLetterQueue() == null
                                        ? "dlq." + edge.id()
                                        : edge.deadLetterQueue();
                        var retry =
                                new RetryPolicy(
                                        plan.retries() + 1,
                                        edge.retryPolicy() != null
                                                        && edge.retryPolicy().backoffMs() > 0
                                                ? edge.retryPolicy().backoffMs()
                                                : 1000);
                        if (queue.equals(edge.deadLetterQueue())
                                && retry.equals(edge.retryPolicy())) continue;
                        scope.add(edge.sourceNodeId());
                        scope.add(edge.targetNodeId());
                        changes.add(
                                new Operation(
                                        UUID.randomUUID(),
                                        UPDATE_EDGE,
                                        edge.id(),
                                        json.valueToTree(
                                                Map.of(
                                                        "retryPolicy",
                                                        retry,
                                                        "failureBehavior",
                                                        "DEAD_LETTER",
                                                        "deadLetterQueue",
                                                        queue)),
                                        "Retry "
                                                + plan.retries()
                                                + " times after the initial attempt, then route to "
                                                + queue,
                                        edge.id().toString()));
                    }
                title = "Bound retries and isolate failed deliveries";
            }
            case REMOVE_DATABASE -> {
                if (target.componentType() != ComponentType.DATABASE
                        || !plan.requestedChange()
                                .matches("(?is).*\\b(remove|delete|retire|eliminate|drop)\\b.*"))
                    throw invalid("EXPLICIT_DATABASE_REMOVAL_REQUIRED");
                scope.clear();
                for (var edge : graph.edges())
                    if (touches(edge, id)) {
                        scope.add(edge.sourceNodeId());
                        scope.add(edge.targetNodeId());
                        changes.add(
                                op(
                                        REMOVE_EDGE,
                                        edge.id(),
                                        null,
                                        "Disconnect "
                                                + edge.protocol()
                                                + " dependency on "
                                                + target.displayName()));
                    }
                scope.remove(id);
                for (var d : graph.decisions())
                    if (d.nodeIds().contains(id)) {
                        var updates = new LinkedHashMap<String, Object>();
                        updates.put(
                                "nodeIds",
                                d.nodeIds().stream().filter(node -> !node.equals(id)).toList());
                        if (d.status() == ArchitectureDecision.Status.ACCEPTED
                                || d.status() == ArchitectureDecision.Status.PROPOSED)
                            updates.put("status", "SUPERSEDED");
                        changes.add(
                                op(
                                        UPDATE_DECISION,
                                        d.id(),
                                        updates,
                                        "Retire the removed database reference in " + d.title()));
                    }
                changes.add(
                        op(
                                REMOVE_NODE,
                                id,
                                null,
                                "Remove " + target.displayName() + " from the diagram"));
                title = "Retire " + shorten(target.displayName(), 100);
            }
            case CIRCUIT_BREAKER -> {
                if (plan.peerId() == null || plan.peerId().equals(id))
                    throw invalid("INVALID_PEER");
                scope.add(plan.peerId());
                for (var edge : graph.edges())
                    if (edge.sourceNodeId().equals(id)
                            && edge.targetNodeId().equals(plan.peerId())
                            && edge.communicationType() == CommunicationType.SYNCHRONOUS
                            && edge.circuitBreaker() == null)
                        changes.add(
                                op(
                                        UPDATE_EDGE,
                                        edge.id(),
                                        Map.of("circuitBreaker", new CircuitBreaker(50, 30000)),
                                        "Open the circuit at 50% failures for 30 seconds"));
                title = "Protect synchronous calls with a circuit breaker";
            }
            default -> throw invalid("UNSUPPORTED_CHANGE");
        }
        if (changes.isEmpty()) throw invalid("NO_APPLICABLE_CHANGE");
        var conflicts = DecisionConflicts.find(graph, plan);
        boolean replacing = !conflicts.isEmpty();
        if (replacing && graph.decisions().size() >= 50) throw invalid("DECISION_LIMIT");
        for (var conflict : conflicts) {
            if (changes.stream().noneMatch(op -> op.targetId().equals(conflict.decisionId())))
                changes.add(
                        op(
                                UPDATE_DECISION,
                                conflict.decisionId(),
                                Map.of("status", "SUPERSEDED"),
                                "Supersede " + conflict.title() + " only with explicit approval"));
        }
        if (graph.decisions().size() < 50) {
            var decision =
                    new ArchitectureDecision(
                            UUID.randomUUID(),
                            title,
                            plan.expectedBenefits().getFirst(),
                            replacing
                                    ? ArchitectureDecision.Status.ACCEPTED
                                    : ArchitectureDecision.Status.PROPOSED,
                            List.copyOf(scope),
                            plan.references(),
                            plan.requestedChange(),
                            title,
                            "Keep the existing design",
                            String.join("\n", plan.expectedBenefits()),
                            String.join("\n", plan.potentialRisks()),
                            "Assumptions to verify: " + String.join("\n", plan.newAssumptions()),
                            replacing
                                    ? conflicts.stream()
                                            .map(DecisionConflicts.Conflict::decisionId)
                                            .toList()
                                    : null);
            changes.add(
                    new Operation(
                            UUID.randomUUID(),
                            ADD_DECISION,
                            decision.id(),
                            json.valueToTree(decision),
                            replacing
                                    ? "Approve the revised decision with this change"
                                    : "Record the proposed rationale for the complete change",
                            replacing ? "core" : "decision"));
        }
        return new GraphPatch(proposalId, plan, List.copyOf(changes));
    }

    private static boolean touches(ArchitectureEdge e, UUID id) {
        return e.sourceNodeId().equals(id) || e.targetNodeId().equals(id);
    }

    private Operation op(Type type, UUID target, Object value, String explanation) {
        return new Operation(
                UUID.randomUUID(),
                type,
                target,
                value == null ? null : json.valueToTree(value),
                explanation,
                "core");
    }

    private static String shorten(String text, int len) {
        return text.length() > len ? text.substring(0, len - 1) + "…" : text;
    }

    private static Position position(ArchitectureGraph graph, ArchitectureNode target) {
        double x = target.position().x() + target.dimensions().width() + 90;
        double y = target.position().y();
        for (int i = 0; i < 150; i++, y += 115) {
            boolean free = true;
            for (var n : graph.nodes())
                if (x < n.position().x() + n.dimensions().width() + 20
                        && x + 230 > n.position().x()
                        && y < n.position().y() + n.dimensions().height() + 20
                        && y + 96 > n.position().y()) {
                    free = false;
                    break;
                }
            if (free) return new Position(x, y);
        }
        throw invalid("NO_FREE_CANVAS_SPACE");
    }
}
