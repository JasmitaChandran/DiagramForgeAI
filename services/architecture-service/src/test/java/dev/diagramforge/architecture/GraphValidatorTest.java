package dev.diagramforge.architecture;

import jakarta.validation.Validation;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static dev.diagramforge.architecture.ArchitectureNode.*;
import static dev.diagramforge.architecture.ArchitectureEdge.*;

class GraphValidatorTest {
    private static final GraphValidator validator = new GraphValidator(
            Validation.buildDefaultValidatorFactory().getValidator(), new JsonMapper());
    static ArchitectureNode node(int i) {
        return new ArchitectureNode(new UUID(1, i), "node " + i, ComponentType.MICROSERVICE, "Java", null,
                new Position(1.5, 3d), new Dimensions(100d, 80d), List.of("Serve"), new Deployment("test", "local", 2),
                Map.of("port", "8080"), List.of(new EvidenceReference(new UUID(3, i), new UUID(4, i), "1", "chunk")),
                new Availability(99.9, Redundancy.ACTIVE_ACTIVE), null);
    }

    private ArchitectureEdge edge(int id, int from, int to) {
        return new ArchitectureEdge(new UUID(2, id), node(from).id(), node(to).id(), "HTTP",
                CommunicationType.SYNCHRONOUS, DependencyType.REQUIRED, null, 1000,
                new RetryPolicy(2, 50), FailureBehavior.FAIL_FAST, Criticality.HIGH);
    }

    static ArchitectureGraph graph() {
        return ArchitectureGraph.empty().withNodes(List.of(node(1), node(2)));
    }

    private void rejects(ArchitectureGraph graph, String code) {
        var report = validator.inspect(graph);
        assertFalse(report.valid());
        assertEquals(code, report.issues().getFirst().code());
    }

    @Test
    void disconnectedSubgraphsAreWarningsEvenWithoutIsolatedNodes() {
        var graph = graph().withNodes(List.of(node(1), node(2), node(3), node(4)))
                .withEdges(List.of(edge(1, 2, 1), edge(2, 3, 4)));
        var report = validator.inspect(graph);
        assertTrue(report.valid());
        assertEquals(List.of(node(1).id(), node(3).id()), report.issues().getFirst().elementIds());
        assertEquals(report, validator.inspect(graph));
    }

    @Test
    void cyclesTerminateAndDeletionRemovesOnlyIncidentEdges() {
        var loop = graph().withEdges(List.of(edge(1, 1, 2), edge(2, 2, 1), edge(3, 2, 2)));
        assertTrue(validator.inspect(loop).issues().isEmpty());
        var remaining = GraphEdits.node(loop, node(1).id(), null);
        assertEquals(List.of(edge(3, 2, 2)), remaining.edges());
        assertEquals(3, loop.edges().size());
    }

    @Test
    void invalidReferencesAndIdCollisionsAreErrors() {
        rejects(graph().withNodes(List.of(node(1), node(1))), "DUPLICATE_ID");
        rejects(graph().withEdges(List.of(edge(1, 1, 3))), "MISSING_ENDPOINT");
        rejects(graph().withEdges(List.of(edge(1, 1, 2), edge(1, 2, 1))), "DUPLICATE_ID");
        rejects(graph().withGroups(List.of(new ArchitectureGraph.Group(node(1).id(), "Duplicate",
                node(1).position(), node(1).dimensions()))), "DUPLICATE_ID");
        rejects(graph().withNodes(Arrays.asList(node(1), null)), "INVALID_FIELDS");
    }

    @Test
    void rejectsInvalidRetryAndFailureModes() {
        var bad = new ArchitectureEdge(UUID.randomUUID(), node(1).id(), node(2).id(), "HTTP",
                CommunicationType.SYNCHRONOUS, DependencyType.REQUIRED, "", 1,
                new RetryPolicy(2, 0), FailureBehavior.DEAD_LETTER, Criticality.HIGH);
        var report = validator.inspect(graph().withEdges(List.of(bad)));
        assertFalse(report.valid());
        assertEquals(List.of("INVALID_DEAD_LETTER_MODE", "RETRY_REQUIRES_BACKOFF"),
                report.issues().stream().map(ArchitectureIssue::code).toList());
    }

    @Test
    void limitsApplyToAggregatesAndIndividualElements() {
        rejects(graph().withNodes(Collections.nCopies(101, node(1))), "GRAPH_LIMIT");
        rejects(graph().withEdges(Collections.nCopies(301, edge(1, 1, 2))), "GRAPH_LIMIT");
        var nodes = new ArrayList<ArchitectureNode>();
        for (int i = 1; i <= 90; i++) {
            nodes.add(new ArchitectureNode(node(i).id(), "Name", ComponentType.CUSTOM, null,
                    "x".repeat(1800), node(i).position(), node(i).dimensions(), null, null, null, null, null, null));
        }
        rejects(graph().withNodes(nodes), "GRAPH_LIMIT");
        rejects(graph().withEdges(List.of(new ArchitectureEdge(UUID.randomUUID(), node(1).id(), node(2).id(),
                "HTTP", null, DependencyType.REQUIRED, null, -1, null, FailureBehavior.DEGRADE, Criticality.LOW))),
                "INVALID_FIELDS");
    }
}
