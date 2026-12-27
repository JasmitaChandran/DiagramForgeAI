package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.GraphHistory.*;
import static dev.diagramforge.architecture.GraphPatchTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.node.ObjectNode;

import java.util.*;
import java.util.stream.Collectors;

class GraphHistoryTest {
    final GraphHistory history = new GraphHistory(json);
    final ArchitectureVersion initial = head(chain()).version();

    ArchitectureVersion change(String nodeField, Object value, String edgeField, Object link) {
        ObjectNode graph = json.valueToTree(initial.graph());
        if (nodeField != null)
            ((ObjectNode) graph.path("nodes").path(0)).set(nodeField, json.valueToTree(value));
        if (edgeField != null)
            ((ObjectNode) graph.path("edges").path(0)).set(edgeField, json.valueToTree(link));
        return head(json.treeToValue(graph, ArchitectureGraph.class)).version();
    }

    @Test
    void layoutAndRenamesRetainIdentityAndDiffCategories() {
        var moved = change("position", Map.of("x", 300d, "y", 100d), null, null);
        var diff = history.compare(initial, moved);
        assertTrue(diff.layoutOnly());
        assertTrue(diff.changes().stream().allMatch(c -> c.type().equals("MODIFIED")));
        var renamed = change("displayName", "Rename", "protocol", "HTTPS");
        var both = history.compare(initial, renamed);
        assertFalse(both.layoutOnly());
        assertEquals(
                Set.of(Category.DOCUMENTATION, Category.COMMUNICATION),
                both.changes().stream().map(Change::category).collect(Collectors.toSet()));
        assertEquals(
                Category.STRUCTURAL,
                history.compare(
                                initial,
                                change(null, null, "targetNodeId", GraphValidatorTest.node(4).id()))
                        .changes()
                        .getFirst()
                        .category());
        var updated = change("technology", "Kotlin", "timeoutMs", 500);
        assertEquals(
                Set.of(Category.TECHNOLOGY, Category.CONFIGURATION),
                history.compare(initial, updated).changes().stream()
                        .map(Change::category)
                        .collect(Collectors.toSet()));
        var reversed =
                initial.graph()
                        .withNodes(initial.graph().nodes().reversed())
                        .withEdges(initial.graph().edges().reversed());
        assertTrue(history.compare(initial, head(reversed).version()).changes().isEmpty());
    }

    @Test
    void concurrentEditsToSameFieldsRequireExactPathChoicesForBothNodesAndEdges() {
        var target = change("technology", "Spring", "protocol", "HTTPS");
        var source = change("technology", "Quarkus", "protocol", "gRPC");
        var pending = history.merge(initial, target, source, Map.of());
        assertEquals(2, pending.conflicts().size());
        var choices = new HashMap<String, Side>();
        for (var c : pending.conflicts())
            choices.put(c.path(), c.path().startsWith("/edges/") ? Side.SOURCE : Side.TARGET);
        var result = history.merge(initial, target, source, choices);
        assertEquals("Spring", result.graph().nodes().getFirst().technology());
        assertEquals("gRPC", result.graph().edges().getFirst().protocol());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> history.merge(initial, target, source, Map.of("/bogus", Side.TARGET)));
    }

    @Test
    void changesOnDifferentFieldsOfOneElementCombineAndDeleteEditRequiresChoice() {
        var target = change("displayName", "Checkout", "protocol", "HTTPS");
        var source = change("technology", "Kotlin", "timeoutMs", 250);
        var result = history.merge(initial, target, source, Map.of());
        assertTrue(result.conflicts().isEmpty());
        assertEquals("Checkout", result.graph().nodes().getFirst().displayName());
        assertEquals("Kotlin", result.graph().nodes().getFirst().technology());
        assertEquals(250, result.graph().edges().getFirst().timeoutMs());
        var deletion =
                head(GraphEdits.node(initial.graph(), GraphValidatorTest.node(1).id(), null))
                        .version();
        var conflict = history.merge(initial, target, deletion, Map.of());
        assertEquals(2, conflict.conflicts().size());
        assertTrue(conflict.conflicts().stream().allMatch(c -> c.source() == null));
    }

    @Test
    void conflictingNewReferenceAndDeletionCanBeResolvedInEitherDirection() {
        var base = head(GraphValidatorTest.graph()).version();
        var removal =
                head(GraphEdits.node(base.graph(), GraphValidatorTest.node(1).id(), null))
                        .version();
        var addition = head(base.graph().withEdges(List.of(edge(1, 1, 2)))).version();
        var conflicts = history.merge(base, removal, addition, Map.of()).conflicts();
        assertEquals(2, conflicts.size());
        for (Side side : Side.values()) {
            var choices = conflicts.stream().collect(Collectors.toMap(Conflict::path, c -> side));
            var graph = history.merge(base, removal, addition, choices).graph();
            assertEquals(side == Side.SOURCE ? addition.graph() : removal.graph(), graph);
            assertTrue(validator.inspect(graph).valid());
        }
    }

    @Test
    void mergeBaseTraversesBothParentsAndFailsClosedOnCrissCross() {
        UUID a = UUID.randomUUID(),
                b = UUID.randomUUID(),
                c = UUID.randomUUID(),
                d = UUID.randomUUID(),
                e = UUID.randomUUID();
        var dag =
                List.of(
                        new Parents(a, null, null),
                        new Parents(b, a, null),
                        new Parents(c, a, null),
                        new Parents(d, b, c),
                        new Parents(e, c, b));
        assertEquals(c, ancestor(dag, d, c));
        assertEquals(a, ancestor(dag, c, b));
        assertThrows(GraphErrors.Invalid.class, () -> ancestor(dag, d, e));
    }

    @Test
    void retiredRecordsDoNotBlockAChange() {
        for (var status : ArchitectureDecision.Status.values()) {
            var d =
                    new ArchitectureDecision(
                            UUID.randomUUID(),
                            "Do not add caches",
                            "No stale reads",
                            status,
                            List.of(),
                            List.of());
            var g = chain().withDecisions(List.of(d));
            var p =
                    plan(
                            head(g),
                            GraphPatch.Action.ADD_CACHE,
                            GraphValidatorTest.node(1).id(),
                            null,
                            "Redis");
            assertEquals(
                    status == ArchitectureDecision.Status.ACCEPTED ? 1 : 0,
                    DecisionConflicts.find(g, p).size());
        }
    }
}
