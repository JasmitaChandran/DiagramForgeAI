package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.*;
import static dev.diagramforge.architecture.GraphPatch.*;
import static dev.diagramforge.architecture.GraphValidatorTest.node;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.util.*;

class GraphPatchTest {
    static final JsonMapper json = new JsonMapper();
    static final GraphValidator validator =
            new GraphValidator(Validation.buildDefaultValidatorFactory().getValidator(), json);
    static final Engine engine = new Engine(validator, json);
    static final PatchCompiler compiler = new PatchCompiler(json);
    static final ImpactAnalyzer analyzer = new ImpactAnalyzer();

    static Plan plan(Architecture head, Action action, UUID target, UUID peer, String tech) {
        return new Plan(
                head.id(),
                head.version().id(),
                head.branch().revision(),
                "Remove the shared database or add caching",
                action,
                target,
                peer,
                tech,
                3,
                List.of("Benefit"),
                List.of("Risk"),
                List.of("Assumption"),
                List.of(),
                "NO_MATCH",
                List.of(),
                "test",
                "v3",
                List.of(json.readTree("{}")));
    }

    static ArchitectureEdge edge(int key, int a, int b) {
        return new ArchitectureEdge(
                new UUID(7, key),
                node(a).id(),
                node(b).id(),
                "HTTP",
                CommunicationType.SYNCHRONOUS,
                DependencyType.REQUIRED,
                null,
                1000,
                null,
                FailureBehavior.FAIL_FAST,
                Criticality.HIGH);
    }

    static ArchitectureGraph chain() {
        return ArchitectureGraph.empty()
                .withNodes(List.of(node(1), node(2), node(3), node(4), node(5)))
                .withEdges(
                        List.of(
                                edge(1, 1, 2),
                                edge(2, 2, 3),
                                edge(3, 3, 4),
                                edge(4, 3, 2),
                                edge(5, 4, 5)));
    }

    static Architecture head(ArchitectureGraph g) {
        var version = UUID.randomUUID();
        return new Architecture(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new ArchitectureBranch("main", 0, version),
                new ArchitectureVersion(
                        version,
                        null,
                        UUID.randomUUID(),
                        java.time.Instant.now(),
                        "Example",
                        "",
                        g),
                List.of());
    }

    static List<UUID> ids(GraphPatch patch) {
        return patch.operations().stream().map(Operation::id).toList();
    }

    @Test
    void reverseImpactTerminatesOnCyclesAndKeepsDownstreamSeparate() {
        var g = chain();
        var patch =
                compiler.compile(
                        UUID.randomUUID(),
                        plan(head(g), Action.CIRCUIT_BREAKER, node(3).id(), node(4).id(), ""),
                        g);
        var result = engine.apply(g, patch, ids(patch));
        var report = analyzer.analyze(g, result);
        assertEquals(Set.of(node(3).id(), node(4).id()), report.direct());
        assertEquals(Set.of(node(1).id(), node(2).id()), report.transitive());
        assertTrue(
                report.paths().stream()
                        .anyMatch(
                                p ->
                                        p.nodes()
                                                .equals(
                                                        List.of(
                                                                node(1).id(),
                                                                node(2).id(),
                                                                node(3).id()))));
        assertTrue(
                report.paths().stream()
                        .anyMatch(
                                p ->
                                        p.direction().equals("DEPENDENCY")
                                                && p.nodes()
                                                        .equals(
                                                                List.of(
                                                                        node(4).id(),
                                                                        node(5).id()))));
        assertEquals(report, analyzer.analyze(g, result));
        assertEquals(1, report.changedPaths().size());
        assertEquals(1, report.decisions().size());
        assertNull(g.edges().get(2).circuitBreaker());
        assertEquals(50, result.edges().get(2).circuitBreaker().failureRatePercent());
        assertTrue(
                report.paths().stream()
                        .allMatch(p -> new HashSet<>(p.nodes()).size() == p.nodes().size()));
    }

    @Test
    void compatibleSelectionPreservesOriginalIdentityAndLayout() {
        var g = chain();
        var patch =
                compiler.compile(
                        UUID.randomUUID(),
                        plan(head(g), Action.ADD_CACHE, node(3).id(), null, "Redis"),
                        g);
        var ids = ids(patch);
        var result = engine.apply(g, patch, ids.subList(0, 2));
        assertTrue(result.decisions().isEmpty());
        assertEquals(g.nodes(), result.nodes().subList(0, 5));
        assertEquals("Redis", result.nodes().getLast().technology());
        assertEquals(result.nodes().getLast().id(), result.edges().getLast().targetNodeId());
        assertTrue(validator.inspect(result).valid());
        assertThrows(
                GraphErrors.Invalid.class, () -> engine.apply(g, patch, List.of(ids.getFirst())));
        assertThrows(
                GraphErrors.Invalid.class, () -> engine.apply(g, patch, List.of(ids.getLast())));
        assertThrows(
                GraphErrors.Invalid.class,
                () -> engine.apply(g, patch, List.of(ids.getFirst(), ids.getFirst())));
        assertThrows(
                GraphErrors.Invalid.class,
                () -> engine.apply(g, patch, List.of(UUID.randomUUID())));
    }

    @Test
    void extractingAuthenticationMovesOnlyCredentialResponsibilities() {
        var original = json.valueToTree(node(1));
        ((tools.jackson.databind.node.ObjectNode) original)
                .putArray("responsibilities")
                .add("Handle login and tokens")
                .add("Manage profiles");
        var service = json.treeToValue(original, ArchitectureNode.class);
        var graph = chain().withNodes(List.of(service, node(2), node(3), node(4), node(5)));
        var request = plan(head(graph), Action.EXTRACT_AUTH, service.id(), null, "");
        var patch = compiler.compile(UUID.randomUUID(), request, graph);
        var next = engine.apply(graph, patch, ids(patch));
        assertEquals(
                List.of("Manage profiles", "Delegate authentication to Authentication Service"),
                next.nodes().getFirst().responsibilities());
        assertEquals(List.of("Handle login and tokens"), next.nodes().getLast().responsibilities());
        assertEquals(next.nodes().getLast().id(), next.edges().getLast().targetNodeId());
        assertEquals("HTTPS", next.edges().getLast().protocol());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> compiler.compile(UUID.randomUUID(), request, next));
    }

    private ArchitectureGraph deliveries() {
        var raw = (tools.jackson.databind.node.ObjectNode) json.valueToTree(node(2));
        raw.put("displayName", "RabbitMQ broker")
                .put("technology", "RabbitMQ")
                .put("componentType", "MESSAGE_BROKER");
        var inbound =
                new ArchitectureEdge(
                        new UUID(7, 1),
                        node(1).id(),
                        node(2).id(),
                        "AMQP",
                        CommunicationType.ASYNCHRONOUS,
                        DependencyType.REQUIRED,
                        null,
                        1000,
                        new RetryPolicy(2, 300),
                        FailureBehavior.FAIL_FAST,
                        Criticality.HIGH);
        var outbound =
                new ArchitectureEdge(
                        new UUID(7, 2),
                        node(2).id(),
                        node(3).id(),
                        "AMQP",
                        CommunicationType.EVENT_DRIVEN,
                        DependencyType.REQUIRED,
                        null,
                        1000,
                        null,
                        FailureBehavior.FAIL_FAST,
                        Criticality.HIGH);
        return ArchitectureGraph.empty()
                .withNodes(List.of(node(1), json.treeToValue(raw, ArchitectureNode.class), node(3)))
                .withEdges(List.of(inbound, outbound, edge(3, 1, 3)));
    }

    @Test
    void replacingBrokerPreservesIdentityAndMigratesBothDirectionsAsOneChange() {
        var graph = deliveries();
        var request = plan(head(graph), Action.REPLACE_BROKER, node(2).id(), null, "Kafka");
        var patch = compiler.compile(UUID.randomUUID(), request, graph);
        assertThrows(
                GraphErrors.Invalid.class,
                () -> engine.apply(graph, patch, List.of(ids(patch).getFirst())));
        var next = engine.apply(graph, patch, ids(patch));
        assertEquals(graph.nodes().get(1).id(), next.nodes().get(1).id());
        assertEquals("Kafka broker", next.nodes().get(1).displayName());
        assertEquals(
                List.of("Kafka", "Kafka", "HTTP"),
                next.edges().stream().map(ArchitectureEdge::protocol).toList());
        assertEquals(graph.edges().getLast(), next.edges().getLast());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> compiler.compile(UUID.randomUUID(), request, next));
    }

    @Test
    void retryPolicyIncludesInitialAttemptAndKeepsUnselectedEdgesUnchanged() {
        var graph = deliveries();
        var request = plan(head(graph), Action.RETRY_DLQ, node(2).id(), null, "SCOPED");
        var patch = compiler.compile(UUID.randomUUID(), request, graph);
        var partial = engine.apply(graph, patch, List.of(ids(patch).getFirst()));
        var link = partial.edges().getFirst();
        assertEquals(new RetryPolicy(4, 300), link.retryPolicy());
        assertEquals(FailureBehavior.DEAD_LETTER, link.failureBehavior());
        assertEquals("dlq." + link.id(), link.deadLetterQueue());
        assertEquals(graph.edges().get(1), partial.edges().get(1));
        var complete = engine.apply(graph, patch, ids(patch));
        assertEquals(new RetryPolicy(4, 1000), complete.edges().get(1).retryPolicy());
        assertEquals(graph.edges().getLast(), complete.edges().getLast());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> compiler.compile(UUID.randomUUID(), request, complete));
    }

    @Test
    void invalidPatchesCannotLeaveDanglingEdgesOrRewriteIdentity() {
        var g = chain();
        for (var op :
                List.of(
                        new Operation(
                                UUID.randomUUID(),
                                Type.REMOVE_NODE,
                                node(2).id(),
                                null,
                                "",
                                "core"),
                        new Operation(
                                UUID.randomUUID(),
                                Type.REMOVE_EDGE,
                                UUID.randomUUID(),
                                null,
                                "",
                                "core"),
                        new Operation(
                                UUID.randomUUID(),
                                Type.UPDATE_NODE,
                                node(2).id(),
                                json.valueToTree(Map.of("id", node(3).id())),
                                "",
                                "core"),
                        new Operation(
                                UUID.randomUUID(),
                                Type.ADD_NODE,
                                node(2).id(),
                                json.valueToTree(node(2)),
                                "",
                                "core"),
                        new Operation(
                                UUID.randomUUID(),
                                Type.UPDATE_EDGE,
                                edge(1, 1, 2).id(),
                                json.valueToTree(Map.of("targetNodeId", UUID.randomUUID())),
                                "",
                                "core"))) {
            var patch = new GraphPatch(UUID.randomUUID(), null, List.of(op));
            assertThrows(GraphErrors.Invalid.class, () -> engine.apply(g, patch, ids(patch)));
        }
        assertEquals(chain(), g);
    }

    @Test
    void removedDatabaseRetiresDecisionAndReportsEveryLostCommunicationPath() {
        var n = node(4);
        var database = json.valueToTree(n);
        ((tools.jackson.databind.node.ObjectNode) database).put("componentType", "DATABASE");
        var decision =
                new ArchitectureDecision(
                        UUID.randomUUID(),
                        "Storage",
                        "Shared",
                        ArchitectureDecision.Status.ACCEPTED,
                        List.of(n.id()),
                        List.of());
        var g =
                new ArchitectureGraph(
                        List.of(
                                node(1),
                                node(2),
                                json.treeToValue(database, ArchitectureNode.class)),
                        List.of(edge(1, 1, 4), edge(2, 2, 4)),
                        null,
                        null,
                        List.of(decision),
                        null);
        var patch =
                compiler.compile(
                        UUID.randomUUID(),
                        plan(head(g), Action.REMOVE_DATABASE, n.id(), null, ""),
                        g);
        var after = engine.apply(g, patch, ids(patch));
        assertTrue(after.edges().isEmpty());
        assertEquals(ArchitectureDecision.Status.SUPERSEDED, after.decisions().getFirst().status());
        var report = analyzer.analyze(g, after);
        assertEquals(g.edges(), report.brokenDependencies());
        assertTrue(report.decisions().contains(decision.id()));
        assertTrue(validator.inspect(after).valid());
    }
}
