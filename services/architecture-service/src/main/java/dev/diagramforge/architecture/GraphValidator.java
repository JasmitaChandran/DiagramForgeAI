package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.CommunicationType.*;
import static dev.diagramforge.architecture.ArchitectureIssue.Severity.*;

import jakarta.validation.Validator;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** All writes and dry runs share the same validation path. */
@Component
class GraphValidator {
    static final int BYTE_LIMIT = 120 * 1024;
    private final Validator fields;
    private final ObjectMapper mapper;

    GraphValidator(Validator fields, ObjectMapper mapper) {
        this.fields = fields;
        this.mapper = mapper;
    }

    record Report(boolean valid, List<ArchitectureIssue> issues) {}

    Report inspect(ArchitectureGraph graph) {
        var issues = new ArrayList<ArchitectureIssue>();
        if (graph.nodes() != null && graph.nodes().size() > 100
                || graph.edges() != null && graph.edges().size() > 300
                || graph.groups().size() > 50
                || graph.decisions().size() > 50
                || graph.proposals().size() > 50) {
            return invalid("GRAPH_LIMIT");
        }
        if (!fields.validate(graph).isEmpty()) return invalid("INVALID_FIELDS");
        var encoded = mapper.writeValueAsBytes(graph);
        if (encoded.length > BYTE_LIMIT) return invalid("GRAPH_LIMIT");
        // PostgreSQL jsonb cannot store the null character.
        if (new String(encoded, java.nio.charset.StandardCharsets.UTF_8).contains("\\u0000")) {
            return invalid("UNSUPPORTED_TEXT");
        }

        Set<UUID> ids = new HashSet<>(), groups = new HashSet<>();
        Map<UUID, List<UUID>> adjacency = new LinkedHashMap<>();
        for (var group : graph.groups()) {
            register(ids, group, issues);
            groups.add(group.id());
        }
        for (var node : graph.nodes()) {
            register(ids, node, issues);
            adjacency.put(node.id(), new ArrayList<>());
            if (node.groupId() != null && !groups.contains(node.groupId())) {
                issues.add(error("MISSING_GROUP", node.id()));
            }
            if (node.evidenceReferences() != null) {
                node.evidenceReferences().forEach(ref -> register(ids, ref, issues));
            }
            if (node.availability() != null
                    && node.availability().redundancy() != ArchitectureNode.Redundancy.NONE
                    && node.deployment() != null
                    && node.deployment().replicas() < 2) {
                issues.add(error("REDUNDANCY_REQUIRES_REPLICAS", node.id()));
            }
        }
        Map<UUID, ArchitectureEdge> links = new HashMap<>();
        for (var edge : graph.edges()) links.put(edge.id(), edge);
        for (var edge : graph.edges()) {
            var facts = edge.facts();
            if (Boolean.TRUE.equals(facts.timeoutDisabled()) && edge.timeoutMs() != null)
                issues.add(error("CONTRADICTORY_TIMEOUT", edge.id()));
            if (Boolean.TRUE.equals(facts.transactionalOutbox())
                    && edge.communicationType() != ASYNCHRONOUS
                    && edge.communicationType() != EVENT_DRIVEN)
                issues.add(error("INVALID_OUTBOX_MODE", edge.id()));
            if (facts.alternativeEdgeId() != null) {
                var other = links.get(facts.alternativeEdgeId());
                if (other == null
                        || !other.sourceNodeId().equals(edge.sourceNodeId())
                        || other.targetNodeId().equals(edge.targetNodeId())
                        || other.dependencyType() != ArchitectureEdge.DependencyType.OPTIONAL)
                    issues.add(error("INVALID_ALTERNATIVE_EDGE", edge.id()));
            }
            register(ids, edge, issues);
            var source = adjacency.get(edge.sourceNodeId());
            var target = adjacency.get(edge.targetNodeId());
            if (source == null || target == null) {
                issues.add(error("MISSING_ENDPOINT", edge.id()));
            } else {
                // Direction remains on the edge. Connectivity alone treats it as undirected.
                source.add(edge.targetNodeId());
                target.add(edge.sourceNodeId());
            }
            if (edge.failureBehavior() == ArchitectureEdge.FailureBehavior.DEAD_LETTER
                    && edge.communicationType() != ASYNCHRONOUS
                    && edge.communicationType() != EVENT_DRIVEN) {
                issues.add(error("INVALID_DEAD_LETTER_MODE", edge.id()));
            }
            if (edge.deadLetterQueue() != null
                    && edge.failureBehavior() != ArchitectureEdge.FailureBehavior.DEAD_LETTER)
                issues.add(error("INVALID_DEAD_LETTER_QUEUE", edge.id()));
            if (edge.circuitBreaker() != null && edge.communicationType() != SYNCHRONOUS)
                issues.add(error("INVALID_CIRCUIT_BREAKER_MODE", edge.id()));
            var retry = edge.retryPolicy();
            if (retry != null && retry.maxAttempts() > 1 && retry.backoffMs() == 0) {
                issues.add(error("RETRY_REQUIRES_BACKOFF", edge.id()));
            }
        }
        var successors = new HashMap<UUID, UUID>();
        for (var decision : graph.decisions()) {
            if (decision.supersedes() != null)
                for (UUID prior : decision.supersedes()) {
                    if (successors.put(prior, decision.id()) != null
                            || decision.id().equals(prior)
                            || graph.decisions().stream()
                                    .noneMatch(
                                            d ->
                                                    d.id().equals(prior)
                                                            && d.status()
                                                                    == ArchitectureDecision.Status
                                                                            .SUPERSEDED)
                            || decision.status() == ArchitectureDecision.Status.PROPOSED
                            || decision.status() == ArchitectureDecision.Status.REJECTED)
                        issues.add(error("INVALID_SUPERSESSION", decision.id()));
                }
            register(ids, decision, issues);
            decision.evidenceReferences().forEach(ref -> register(ids, ref, issues));
            references(decision.id(), decision.nodeIds(), adjacency.keySet(), issues);
        }
        // Each predecessor has at most one successor. Reject circular imported or merged chains.
        for (var first : successors.keySet()) {
            var seen = new HashSet<UUID>();
            for (UUID id = first; id != null; id = successors.get(id))
                if (!seen.add(id)) return invalid("CYCLIC_SUPERSESSION");
        }
        for (var proposal : graph.proposals()) {
            register(ids, proposal, issues);
            references(proposal.id(), proposal.nodeIds(), adjacency.keySet(), issues);
        }
        if (!issues.isEmpty()) return new Report(false, List.copyOf(issues));
        return new Report(true, connectivity(adjacency));
    }

    private static Report invalid(String code) {
        return new Report(false, List.of(new ArchitectureIssue(ERROR, code, List.of())));
    }

    private static ArchitectureIssue error(String code, UUID id) {
        return new ArchitectureIssue(ERROR, code, List.of(id));
    }

    private static void register(
            Set<UUID> ids, ArchitectureGraph.Element element, List<ArchitectureIssue> issues) {
        if (!ids.add(element.id())) issues.add(error("DUPLICATE_ID", element.id()));
    }

    private static void references(
            UUID id, List<UUID> refs, Set<UUID> nodes, List<ArchitectureIssue> issues) {
        if (!nodes.containsAll(refs) || new HashSet<>(refs).size() != refs.size()) {
            issues.add(error("INVALID_NODE_REFERENCES", id));
        }
    }

    private static List<ArchitectureIssue> connectivity(Map<UUID, List<UUID>> adjacency) {
        var representatives = new ArrayList<UUID>();
        var seen = new HashSet<UUID>();
        var queue = new ArrayDeque<UUID>();
        for (UUID start : adjacency.keySet()) {
            if (!seen.add(start)) continue;
            representatives.add(start);
            queue.add(start);
            while (!queue.isEmpty()) {
                for (var next : adjacency.get(queue.remove())) {
                    if (seen.add(next)) queue.add(next);
                }
            }
        }
        return representatives.size() <= 1
                ? List.of()
                : List.of(
                        new ArchitectureIssue(
                                WARNING, "DISCONNECTED_COMPONENTS", List.copyOf(representatives)));
    }
}
