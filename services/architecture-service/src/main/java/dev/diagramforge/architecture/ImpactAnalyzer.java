package dev.diagramforge.architecture;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * An edge points from a caller to its dependency. Never traverse a union of incompatible revisions.
 */
@Component
class ImpactAnalyzer {
    record Path(String version, String direction, List<UUID> nodes) {}

    record Change(UUID edgeId, ArchitectureEdge before, ArchitectureEdge after) {}

    record Report(
            Set<UUID> direct,
            Set<UUID> transitive,
            List<Path> paths,
            List<Change> changedPaths,
            List<ArchitectureEdge> brokenDependencies,
            Set<UUID> decisions,
            Set<String> infrastructure,
            Set<String> security,
            Set<String> reliability) {}

    Report analyze(ArchitectureGraph before, ArchitectureGraph after) {
        var direct = new LinkedHashSet<UUID>();
        var transitive = new LinkedHashSet<UUID>();
        var changes = new ArrayList<Change>();
        var broken = new ArrayList<ArchitectureEdge>();
        var infrastructure = new LinkedHashSet<String>();
        var security = new LinkedHashSet<String>();
        var reliability = new LinkedHashSet<String>();
        var oldNodes = index(before.nodes());
        var nodes = index(after.nodes());
        for (UUID id : changed(oldNodes, nodes)) {
            direct.add(id);
            var old = oldNodes.get(id);
            var node = nodes.get(id);
            if (node == null) {
                if (old.componentType() == ArchitectureNode.ComponentType.DATABASE) {
                    security.add(
                            "Review data retention and revoke credentials for "
                                    + old.displayName()
                                    + ".");
                    reliability.add(
                            "Migrate persisted records before retiring " + old.displayName() + ".");
                }
                continue;
            }
            if (old == null || !Objects.equals(old.technology(), node.technology())) {
                infrastructure.add(
                        node.displayName()
                                + " · "
                                + node.componentType()
                                + (node.technology() == null || node.technology().isBlank()
                                        ? ""
                                        : " · " + node.technology()));
                switch (node.componentType()) {
                    case CACHE -> {
                        security.add("Restrict access to cached data and separate tenant keys.");
                        reliability.add("Verify invalidation and fallback on cache misses.");
                    }
                    case AUTH_SERVICE -> {
                        security.add(
                                "Verify token trust, credential ownership and fail-closed login.");
                        reliability.add(
                                "Check login availability during an authentication service"
                                    + " outage.");
                    }
                    case MESSAGE_BROKER -> {
                        security.add("Migrate producer and consumer permissions.");
                        reliability.add(
                                "Verify acknowledgements, ordering and consumer offsets before"
                                    + " cutover.");
                    }
                    default ->
                            security.add(
                                    "Review network permissions for " + node.displayName() + ".");
                }
            }
        }
        var oldEdges = index(before.edges());
        var edges = index(after.edges());
        for (UUID id : changed(oldEdges, edges)) {
            var old = oldEdges.get(id);
            var edge = edges.get(id);
            changes.add(new Change(id, old, edge));
            if (old != null) {
                direct.add(old.sourceNodeId());
                direct.add(old.targetNodeId());
                if (edge == null
                        || !old.sourceNodeId().equals(edge.sourceNodeId())
                        || !old.targetNodeId().equals(edge.targetNodeId())
                        || !old.protocol().equals(edge.protocol())) {
                    broken.add(old);
                    reliability.add(
                            "Check callers of removed or incompatible communication paths.");
                }
            }
            if (edge == null) continue;
            direct.add(edge.sourceNodeId());
            direct.add(edge.targetNodeId());
            if (edge.circuitBreaker() != null) {
                reliability.add(
                        "Validate breaker thresholds, half-open probes and fallback behavior.");
                security.add("Ensure an open circuit cannot bypass authorization.");
            }
            if (edge.deadLetterQueue() != null) {
                infrastructure.add("Dead-letter queue · " + edge.deadLetterQueue());
                security.add("Restrict failed payload access and define retention.");
                reliability.add("Ensure consumers tolerate redelivery and monitor queue depth.");
            }
            if (edge.retryPolicy() != null && edge.retryPolicy().maxAttempts() > 1)
                reliability.add("Account for retry amplification in latency and load budgets.");
        }
        var paths = new ArrayList<Path>();
        for (boolean original : List.of(true, false)) {
            var graph = original ? before : after;
            var label = original ? "ORIGINAL" : "PROPOSED";
            traverse(graph, direct, true, label, paths, transitive);
            traverse(graph, direct, false, label, paths, transitive);
        }
        var decisions = changed(index(before.decisions()), index(after.decisions()));
        for (var d : before.decisions())
            if (d.nodeIds().stream().anyMatch(id -> direct.contains(id) || transitive.contains(id)))
                decisions.add(d.id());
        return new Report(
                direct,
                transitive,
                paths,
                changes,
                broken,
                decisions,
                infrastructure,
                security,
                reliability);
    }

    // Deterministic multi-source BFS. One shortest witness per reachable node and direction.
    // Downstream paths explain exposure but do not turn every downstream data store into an
    // affected caller.
    private static void traverse(
            ArchitectureGraph graph,
            Set<UUID> roots,
            boolean reverse,
            String version,
            List<Path> paths,
            Set<UUID> transitive) {
        var links = new LinkedHashMap<UUID, List<UUID>>();
        for (var n : graph.nodes()) links.put(n.id(), new ArrayList<>());
        for (var e : graph.edges()) {
            UUID from = e.sourceNodeId(), to = e.targetNodeId();
            links.get(reverse ? to : from).add(reverse ? from : to);
        }
        var queue = new ArrayDeque<UUID>();
        var parent = new HashMap<UUID, UUID>();
        for (var id : roots)
            if (links.containsKey(id)) {
                queue.add(id);
                parent.put(id, null);
            }
        while (!queue.isEmpty()) {
            var from = queue.removeFirst();
            for (var to : links.get(from)) {
                if (parent.containsKey(to)) continue;
                parent.put(to, from);
                queue.addLast(to);
                var path = new ArrayList<UUID>();
                for (UUID step = to; step != null; step = parent.get(step)) path.add(step);
                if (reverse) transitive.add(to);
                else Collections.reverse(path);
                paths.add(new Path(version, reverse ? "CALLER" : "DEPENDENCY", path));
            }
        }
    }

    private static <T extends ArchitectureGraph.Element> Map<UUID, T> index(List<T> items) {
        var result = new LinkedHashMap<UUID, T>();
        items.forEach(item -> result.put(item.id(), item));
        return result;
    }

    private static <T> Set<UUID> changed(Map<UUID, T> before, Map<UUID, T> after) {
        var ids = new LinkedHashSet<>(before.keySet());
        ids.addAll(after.keySet());
        ids.removeIf(id -> Objects.equals(before.get(id), after.get(id)));
        return ids;
    }
}
