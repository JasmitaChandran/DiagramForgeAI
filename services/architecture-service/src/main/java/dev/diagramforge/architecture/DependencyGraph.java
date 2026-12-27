package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.CommunicationType.*;
import static dev.diagramforge.architecture.ArchitectureEdge.Criticality.*;
import static dev.diagramforge.architecture.ArchitectureEdge.DependencyType.REQUIRED;

import java.util.*;
import java.util.function.Predicate;

/** Adjacency in saved element order. Edges point from caller to dependency. */
final class DependencyGraph {
    final Map<UUID, ArchitectureNode> nodes = new LinkedHashMap<>();
    final Map<UUID, ArchitectureEdge> edges = new LinkedHashMap<>();
    final Map<UUID, List<ArchitectureEdge>> incoming = new LinkedHashMap<>(),
            outgoing = new LinkedHashMap<>();

    DependencyGraph(ArchitectureGraph graph) {
        for (var n : graph.nodes()) {
            nodes.put(n.id(), n);
            incoming.put(n.id(), new ArrayList<>());
            outgoing.put(n.id(), new ArrayList<>());
        }
        for (var e : graph.edges()) {
            edges.put(e.id(), e);
            outgoing.get(e.sourceNodeId()).add(e);
            incoming.get(e.targetNodeId()).add(e);
        }
    }

    static boolean async(ArchitectureEdge e) {
        return e.communicationType() == ASYNCHRONOUS || e.communicationType() == EVENT_DRIVEN;
    }

    static boolean critical(ArchitectureEdge e) {
        return e.dependencyType() == REQUIRED
                && (e.criticality() == HIGH || e.criticality() == CRITICAL);
    }

    static String setting(ArchitectureNode n, String key) {
        return n.configuration() == null ? "" : n.configuration().getOrDefault(key, "").strip();
    }

    // Kosaraju's two DFS passes. Recursion is bounded by the 100-node graph contract.
    List<List<UUID>> components(Predicate<ArchitectureEdge> include) {
        Set<UUID> seen = new HashSet<>();
        var order = new ArrayList<UUID>();
        for (var id : nodes.keySet()) visit(id, false, include, seen, order);
        seen.clear();
        var result = new ArrayList<List<UUID>>();
        for (var id : order.reversed())
            if (!seen.contains(id)) {
                var members = new ArrayList<UUID>();
                visit(id, true, include, seen, members);
                result.add(List.copyOf(members));
            }
        return result;
    }

    private void visit(
            UUID id,
            boolean reverse,
            Predicate<ArchitectureEdge> include,
            Set<UUID> seen,
            List<UUID> result) {
        if (!seen.add(id)) return;
        for (var edge : (reverse ? incoming : outgoing).get(id))
            if (include.test(edge))
                visit(
                        reverse ? edge.sourceNodeId() : edge.targetNodeId(),
                        reverse,
                        include,
                        seen,
                        result);
        result.add(id);
    }

    // Longest path through the condensation DAG. Each cyclic component counts as one tier.
    List<ArchitectureEdge> longestChain(Predicate<ArchitectureEdge> include) {
        var groups = components(include);
        var tier = new HashMap<UUID, Integer>();
        for (int i = 0; i < groups.size(); i++) for (var id : groups.get(i)) tier.put(id, i);
        var paths = new HashMap<Integer, List<ArchitectureEdge>>();
        List<ArchitectureEdge> longest = List.of();
        for (int i = 0; i < groups.size(); i++) {
            var prefix = paths.getOrDefault(i, List.of());
            for (var node : groups.get(i))
                for (var e : outgoing.get(node)) {
                    if (!include.test(e)) continue;
                    int next = tier.get(e.targetNodeId());
                    if (next == i || paths.getOrDefault(next, List.of()).size() > prefix.size())
                        continue;
                    var path = new ArrayList<>(prefix);
                    path.add(e);
                    paths.put(next, path);
                    if (path.size() > longest.size()) longest = path;
                }
        }
        return longest;
    }
}
