package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ConfigurationReader.*;
import static dev.diagramforge.architecture.DriftDetector.Kind.*;
import static dev.diagramforge.architecture.FailureSimulator.*;
import static dev.diagramforge.architecture.GraphPatchTest.*;
import static dev.diagramforge.architecture.GraphValidatorTest.node;
import static dev.diagramforge.architecture.RequestFlows.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.node.ObjectNode;

import java.util.*;

class ExplorationAlgorithmsTest {
    private final ConfigurationReader reader = new ConfigurationReader();
    private final DriftDetector drift = new DriftDetector(json);
    private final RequestFlows flows = new RequestFlows(new FailureSimulator());

    @Test
    void distinguishesConfigurationFactsFromUncertaintyAndBuildsReviewedCandidate() {
        var a = node(1);
        ObjectNode db = json.valueToTree(node(2));
        db.put("componentType", "DATABASE");
        db.put("technology", "MySQL");
        db.set("configuration", json.valueToTree(Map.of("port", "3306")));
        var inbound = edge(1, 1, 2);
        var graph =
                ArchitectureGraph.empty()
                        .withNodes(
                                List.of(a, json.treeToValue(db, ArchitectureNode.class), node(3)))
                        .withEdges(List.of(inbound));
        var v = head(graph).version();
        var observed =
                reader.read(
                        List.of(
                                new Upload(
                                        Format.COMPOSE,
                                        null,
                                        """
services:
  web:
    depends_on: [broker, database]
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://database:5432/main
  database:
    image: postgres:17
    ports: ["15432:5432"]
  broker:
    image: rabbitmq:4
""")));
        var map = Map.of(a.id(), "web", node(2).id(), "database");
        var report = drift.compare(v, observed, map, false);
        for (var kind : List.of(TECHNOLOGY, PORT, COMMUNICATION))
            assertTrue(
                    report.findings().stream()
                            .anyMatch(
                                    f ->
                                            f.kind() == kind
                                                    && f.classification()
                                                            == DriftDetector.Classification
                                                                    .CONFIRMED_MISMATCH
                                                    && f.actionable()));
        assertTrue(
                report.findings().stream()
                        .anyMatch(
                                f ->
                                        f.kind() == MISSING_SERVICE
                                                && f.classification()
                                                        == DriftDetector.Classification
                                                                .POSSIBLE_MISMATCH));
        assertTrue(
                drift.compare(v, observed, map, true).findings().stream()
                        .anyMatch(
                                f ->
                                        f.kind() == MISSING_SERVICE
                                                && f.classification()
                                                        == DriftDetector.Classification
                                                                .CONFIRMED_MISMATCH));
        assertTrue(
                report.findings().stream()
                        .anyMatch(
                                f ->
                                        f.kind() == SERVICE_MAPPING
                                                && f.classification()
                                                        == DriftDetector.Classification.MATCH));
        var candidate =
                drift.propose(
                        graph,
                        report,
                        report.findings().stream()
                                .filter(DriftDetector.Finding::actionable)
                                .map(DriftDetector.Finding::id)
                                .toList());
        assertEquals("MySQL", graph.nodes().get(1).technology());
        assertEquals(a.id(), candidate.nodes().getFirst().id());
        assertEquals("PostgreSQL", candidate.nodes().get(1).technology());
        assertEquals("5432", candidate.nodes().get(1).configuration().get("port"));
        assertEquals("SQL", candidate.edges().getFirst().protocol());
        assertEquals(4, candidate.nodes().size());
        assertTrue(validator.inspect(candidate).valid());
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        drift.compare(
                                v, observed, Map.of(a.id(), "web", node(2).id(), "web"), false));
        assertTrue(
                drift.compare(v, observed, Map.of(a.id(), "web"), false).findings().stream()
                        .anyMatch(
                                f ->
                                        f.kind() == COMMUNICATION
                                                && f.classification()
                                                        == DriftDetector.Classification
                                                                .UNVERIFIABLE));
        assertThrows(
                GraphErrors.Invalid.class,
                () -> drift.propose(graph, report, List.of(UUID.randomUUID())));
    }

    @Test
    void validatesOrderedDirectedStepsAndBranchAnchors() {
        var v = head(chain()).version();
        var e = v.graph().edges();
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        flows.build(
                                v,
                                new Definition(
                                        v.id(),
                                        "Broken",
                                        List.of(
                                                new Interaction(e.get(0).id(), "First", null),
                                                new Interaction(e.get(4).id(), "Skip", null)),
                                        List.of()),
                                null));
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        flows.build(
                                v,
                                new Definition(
                                        v.id(),
                                        "Broken",
                                        List.of(new Interaction(e.get(0).id(), "First", null)),
                                        List.of(
                                                new Branch(
                                                        "Wrong origin",
                                                        Trigger.ON_FAILURE,
                                                        0,
                                                        List.of(
                                                                new Interaction(
                                                                        e.get(1).id(),
                                                                        "Retry",
                                                                        null))))),
                                null));
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        flows.build(
                                v,
                                new Definition(
                                        v.id(),
                                        "Unknown",
                                        List.of(new Interaction(UUID.randomUUID(), "Read", null)),
                                        List.of()),
                                null));
    }

    @Test
    void exportsSafeMermaidWithAsyncAndFailurePathsAndUsesSimulationState() {
        var first = edge(1, 1, 2);
        ObjectNode second = json.valueToTree(edge(2, 2, 3));
        second.put("communicationType", "ASYNCHRONOUS");
        second.put("protocol", "AMQP");
        var v =
                head(chain().withEdges(
                                        List.of(
                                                first,
                                                json.treeToValue(second, ArchitectureEdge.class),
                                                edge(3, 2, 4))))
                        .version();
        var flow =
                new Definition(
                        v.id(),
                        "Notify",
                        List.of(
                                new Interaction(first.id(), "Accept request", null),
                                new Interaction(edge(2, 2, 3).id(), "Publish\n%%{unsafe}%%", 80)),
                        List.of(
                                new Branch(
                                        "Back up",
                                        Trigger.ON_FAILURE,
                                        1,
                                        List.of(
                                                new Interaction(
                                                        edge(3, 2, 4).id(), "Use fallback", null))),
                                new Branch("Stop", Trigger.ON_FAILURE, 1, List.of())));
        var normal = flows.build(v, flow, null);
        assertEquals("PROPOSED_WORKFLOW", normal.basis());
        assertNull(normal.paths().getFirst().steps().getFirst().assumedLatencyMs());
        assertEquals(
                """
                sequenceDiagram
                    participant P1 as node 1
                    participant P2 as node 2
                    participant P3 as node 3
                    participant P4 as node 4
                    P1->>P2: Accept request [HTTP]
                    alt Main path
                    P2-)P3: Publish unsafe [AMQP] (assumption 80 ms)
                    else Failure at step 2 - Back up
                    P2->>P4: Use fallback [HTTP]
                    else Failure at step 2 - Stop
                    Note over P2: Stop
                    end
                """,
                normal.mermaid());
        var simulation =
                flows.build(
                        v,
                        flow,
                        new Scenario(
                                Kind.NETWORK_TIMEOUT, edge(2, 2, 3).id(), Scope.COMPONENT, null));
        assertEquals(State.UNAVAILABLE, simulation.paths().getFirst().steps().getLast().state());
        assertEquals(State.OPERATIONAL, simulation.paths().get(1).steps().getLast().state());
    }
}
