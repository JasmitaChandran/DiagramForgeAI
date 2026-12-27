package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.ArchitectureEdge.*;
import static dev.diagramforge.architecture.ArchitectureEdge.CommunicationType.*;
import static dev.diagramforge.architecture.ArchitectureEdge.DependencyType.*;
import static dev.diagramforge.architecture.ArchitectureEdge.FailureBehavior.*;
import static dev.diagramforge.architecture.ArchitectureNode.*;
import static dev.diagramforge.architecture.ArchitectureNode.ComponentType.*;
import static dev.diagramforge.architecture.FailureSimulator.*;
import static dev.diagramforge.architecture.FailureSimulator.Kind.*;
import static dev.diagramforge.architecture.FailureSimulator.State.*;
import static dev.diagramforge.architecture.GraphValidatorTest.node;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class AssessmentTest {
    final FailureSimulator simulator = new FailureSimulator();
    final HealthAuditor audit = new HealthAuditor(List.of());
    static final HealthAuditor.Settings DEFAULT = HealthAuditor.Settings.defaults();

    static ArchitectureNode typed(int id, ComponentType type, Map<String, String> config) {
        var n = node(id);
        return new ArchitectureNode(
                n.id(),
                n.displayName(),
                type,
                null,
                null,
                n.position(),
                n.dimensions(),
                null,
                null,
                config,
                null,
                null,
                null);
    }

    static UUID link(int id) {
        return new UUID(5, id);
    }

    static ArchitectureEdge edge(
            int id, int a, int b, CommunicationType mode, DependencyType dep, Semantics facts) {
        return new ArchitectureEdge(
                link(id),
                node(a).id(),
                node(b).id(),
                "HTTP",
                mode,
                dep,
                null,
                500,
                new RetryPolicy(3, 100),
                FAIL_FAST,
                Criticality.CRITICAL,
                mode == SYNCHRONOUS ? new CircuitBreaker(50, 500) : null,
                null,
                facts);
    }

    static ArchitectureEdge sync(int a, int b) {
        return edge(a, a, b, SYNCHRONOUS, REQUIRED, null);
    }

    static ArchitectureGraph graph(List<ArchitectureNode> nodes, ArchitectureEdge... edges) {
        return ArchitectureGraph.empty().withNodes(nodes).withEdges(List.of(edges));
    }

    static ArchitectureVersion version(ArchitectureGraph g) {
        return GraphPatchTest.head(g).version();
    }

    Run run(ArchitectureGraph g, Kind kind, UUID id, Scope scope, Integer latency) {
        return simulator
                .compare(new Scenario(kind, id, scope, latency), version(g), null)
                .runs()
                .getFirst();
    }

    static HealthAuditor.Result rule(HealthAuditor.Report r, String id) {
        return r.results().stream().filter(x -> x.rule().id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void stronglyConnectedComponentsIgnoreAsyncBackEdgesAndHandleSelfLoops() {
        var g =
                graph(
                        List.of(node(1), node(2), node(3), node(4)),
                        sync(1, 2),
                        sync(2, 1),
                        sync(3, 3),
                        sync(4, 2),
                        edge(5, 2, 4, ASYNCHRONOUS, REQUIRED, null));
        var report = audit.audit(UUID.randomUUID(), g, DEFAULT);
        assertEquals(15, report.results().size());
        var cycles = rule(report, "SYNC_CYCLE");
        assertEquals(2, cycles.reviews());
        assertEquals(3, cycles.findings().stream().mapToInt(x -> x.edges().size()).sum());
        assertEquals(1, rule(report, "DLQ").reviews());
        assertEquals(5, rule(report, "REPLAY").unknown());
        assertEquals(0, rule(report, "SYNC_CHAIN").reviews());
    }

    @Test
    void cascadingFailureIsBoundedEvenOnACycleAndDoesNotCrossDisconnectedComponents() {
        var g =
                graph(
                        List.of(node(1), node(2), node(3), node(4), node(5)),
                        sync(1, 2),
                        sync(2, 3),
                        sync(3, 1),
                        edge(4, 3, 4, SYNCHRONOUS, REQUIRED, null));
        var v = version(g);
        var s = new Scenario(SERVICE_OUTAGE, node(4).id(), null, null);
        var a = simulator.compare(s, v, null);
        assertEquals(a, simulator.compare(s, v, null));
        var result = a.runs().getFirst();
        assertEquals(
                List.of(UNAVAILABLE, UNAVAILABLE, UNAVAILABLE, UNAVAILABLE, OPERATIONAL),
                result.nodes().stream().map(Effect::state).toList());
        assertTrue(result.passes() <= 3 * g.nodes().size() + 1);
        assertEquals(g, v.graph());
        assertTrue(
                result.edges().getFirst().recovery().stream().anyMatch(x -> x.contains("breaker")));
    }

    @Test
    void optionalCacheLossIsLocalAndReplicaLossDependsOnMetadata() {
        var cache = typed(2, CACHE, Map.of());
        var g = graph(List.of(node(1), cache), edge(1, 1, 2, CACHE_ACCESS, OPTIONAL, null));
        var result = run(g, CACHE_OUTAGE, cache.id(), null, null);
        assertEquals(DEGRADED, result.nodes().getFirst().state());
        assertEquals(UNAVAILABLE, result.edges().getFirst().state());
        assertEquals(
                UNKNOWN,
                run(g, CACHE_OUTAGE, cache.id(), Scope.REPLICA, null).nodes().getLast().state());
        assertEquals(
                DEGRADED,
                run(g, SERVICE_OUTAGE, node(1).id(), Scope.REPLICA, null)
                        .nodes()
                        .getFirst()
                        .state());
        assertEquals(
                UNAVAILABLE,
                run(g, SERVICE_OUTAGE, node(1).id(), Scope.COMPONENT, null)
                        .nodes()
                        .getFirst()
                        .state());
        assertThrows(
                GraphErrors.Invalid.class, () -> run(g, DATABASE_OUTAGE, cache.id(), null, null));
    }

    @Test
    void brokerFailureUsesOutboxAndSeparatesConsumers() {
        var broker = typed(3, MESSAGE_BROKER, Map.of());
        var facts = new Semantics(null, null, null, true, null, null, null, "Dispatch");
        var g =
                graph(
                        List.of(node(1), node(2), broker, node(4)),
                        edge(1, 1, 3, EVENT_DRIVEN, REQUIRED, facts),
                        edge(2, 2, 3, ASYNCHRONOUS, REQUIRED, null),
                        edge(3, 3, 4, EVENT_DRIVEN, REQUIRED, null));
        var result = run(g, BROKER_OUTAGE, broker.id(), null, null);
        assertEquals(
                List.of(DEGRADED, UNKNOWN, UNAVAILABLE, DEGRADED),
                result.nodes().stream().map(Effect::state).toList());
        assertEquals(DEGRADED, result.workflows().getFirst().state());
    }

    @Test
    void latencyBudgetAlternativeRoutesAndVersionComparisonUseStableIds() {
        var facts = new Semantics(true, true, null, null, false, 200, null, "Checkout");
        var nodes = List.of(node(1), typed(2, EXTERNAL_API, Map.of()), node(3));
        var original = graph(nodes, edge(1, 1, 2, SYNCHRONOUS, REQUIRED, facts));
        var alternate = new Semantics(true, true, null, null, false, 200, link(2), "Checkout");
        var improved =
                graph(
                        nodes,
                        edge(1, 1, 2, SYNCHRONOUS, REQUIRED, alternate),
                        edge(2, 1, 3, SYNCHRONOUS, OPTIONAL, null));
        var result =
                simulator.compare(
                        new Scenario(EXTERNAL_API_OUTAGE, node(2).id(), null, null),
                        version(original),
                        version(improved));
        assertEquals(UNAVAILABLE, result.runs().getFirst().workflows().getFirst().state());
        assertEquals(DEGRADED, result.runs().getLast().nodes().getFirst().state());
        assertEquals(
                DEGRADED,
                run(original, INCREASED_LATENCY, link(1), null, 299).edges().getFirst().state());
        assertEquals(
                UNAVAILABLE,
                run(original, INCREASED_LATENCY, link(1), null, 300).edges().getFirst().state());
        assertEquals(
                UNKNOWN,
                run(graph(nodes, sync(1, 2)), INCREASED_LATENCY, link(1), null, 1)
                        .edges()
                        .getFirst()
                        .state());
        assertEquals(
                UNAVAILABLE,
                run(original, NETWORK_TIMEOUT, link(1), null, null).nodes().getFirst().state());
        assertFalse(
                simulator
                        .compare(
                                new Scenario(NETWORK_TIMEOUT, link(1), null, null),
                                version(original),
                                version(graph(nodes)))
                        .runs()
                        .getLast()
                        .applicable());
        assertFalse(
                GraphPatchTest.validator
                        .inspect(improved.withEdges(List.of(improved.edges().getFirst())))
                        .valid());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> run(original, INCREASED_LATENCY, link(1), null, null));
    }

    @Test
    void auditChecksStorageOwnershipCriticalChainsAndExplicitRiskMetadata() {
        var db = typed(5, DATABASE, Map.of());
        var facts = new Semantics(false, false, null, null, true, 100, null, null);
        var g =
                graph(
                        List.of(
                                typed(
                                        1,
                                        API_GATEWAY,
                                        Map.of(
                                                "authentication",
                                                "MISSING",
                                                "observability",
                                                "DISABLED")),
                                node(2),
                                node(3),
                                node(4),
                                db),
                        sync(1, 2),
                        sync(2, 3),
                        sync(3, 4),
                        edge(4, 4, 5, DATABASE_ACCESS, REQUIRED, facts),
                        edge(5, 2, 5, DATABASE_ACCESS, REQUIRED, null));
        var report =
                audit.audit(
                        UUID.randomUUID(),
                        g,
                        new HealthAuditor.Settings(null, 1, 3, null, Map.of()));
        for (String rule :
                List.of(
                        "SHARED_DB",
                        "SYNC_CHAIN",
                        "FAN_OUT",
                        "REPLAY",
                        "TRANSPORT",
                        "ENTRY_AUTH",
                        "TELEMETRY",
                        "FALLBACK")) assertTrue(rule(report, rule).reviews() > 0, rule);
        assertTrue(rule(report, "SINGLE_POINT").unknown() > 0);
        assertEquals(DEGRADED, run(g, DATABASE_OUTAGE, db.id(), null, null).nodes().get(3).state());
        assertEquals(
                HealthRule.Status.NOT_APPLICABLE,
                rule(
                                audit.audit(
                                        UUID.randomUUID(),
                                        g,
                                        new HealthAuditor.Settings(
                                                HealthRule.Style.MONOLITH, null, null, null, null)),
                                "SHARED_DB")
                        .status());
    }

    @Test
    void scoresDivideWeightAcrossChecksAndExcludeUnknownEvidence() {
        var nodes =
                List.of(
                        typed(1, API_GATEWAY, Map.of("authentication", "MISSING")),
                        node(2),
                        node(3));
        var secure = new Semantics(null, true, null, null, null, null, null, null);
        var graph =
                graph(
                        nodes,
                        edge(1, 1, 2, SYNCHRONOUS, REQUIRED, secure),
                        new ArchitectureEdge(
                                link(2),
                                node(1).id(),
                                node(3).id(),
                                "REST",
                                CommunicationType.SYNCHRONOUS,
                                REQUIRED,
                                null,
                                null,
                                null,
                                FAIL_FAST,
                                Criticality.HIGH));
        var settings =
                new HealthAuditor.Settings(
                        null, null, null, null, Map.of("ENTRY_AUTH", 2, "TRANSPORT", 4));
        var report = audit.audit(UUID.randomUUID(), graph, settings);
        var security = report.categories().get(HealthRule.Category.SECURITY);
        assertEquals(50, security.score()); // 2 passing, 2 review and 2 unknown
        assertEquals(67, security.coverage());
        assertEquals(1, rule(report, "TIMEOUT").unknown());
    }

    @Test
    void fragmentationRespectsConfiguredThresholdAndMissingResponsibilities() {
        var g =
                graph(
                        List.of(node(1), node(2), node(3), node(4), node(5)),
                        sync(1, 5),
                        sync(2, 5),
                        sync(3, 5),
                        sync(4, 5));
        assertEquals(1, rule(audit.audit(UUID.randomUUID(), g, DEFAULT), "FRAGMENTS").reviews());
        var missing =
                g.withNodes(
                        List.of(
                                typed(1, MICROSERVICE, Map.of()),
                                node(2),
                                node(3),
                                node(4),
                                node(5)));
        assertEquals(
                1, rule(audit.audit(UUID.randomUUID(), missing, DEFAULT), "FRAGMENTS").unknown());
    }

    @Test
    void workflowOnOutgoingCallIncludesDirectCallerLossAndDoesNotFailTheProvider() {
        var facts = new Semantics(null, null, null, null, null, null, null, "Billing");
        var g = graph(List.of(node(1), node(2)), edge(1, 1, 2, SYNCHRONOUS, REQUIRED, facts));
        var result = run(g, SERVICE_OUTAGE, node(1).id(), Scope.COMPONENT, null);
        assertEquals(UNAVAILABLE, result.workflows().getFirst().state());
        assertEquals(OPERATIONAL, result.nodes().getLast().state());
    }

    @Test
    void coverageSeparatesAbsentMetadataAndDisabledRulesFromKnownFailures() {
        var g =
                graph(
                        List.of(
                                typed(1, MICROSERVICE, Map.of()),
                                typed(2, MICROSERVICE, Map.of("observability", "ENABLED"))));
        var r = audit.audit(UUID.randomUUID(), g, DEFAULT);
        var score = r.categories().get(HealthRule.Category.OBSERVABILITY);
        assertEquals(50, score.coverage());
        assertEquals(100, score.score());
        assertEquals(2, rule(r, "ISOLATION").reviews());
        var adjusted =
                audit.audit(
                        UUID.randomUUID(),
                        g,
                        new HealthAuditor.Settings(null, null, null, null, Map.of("TELEMETRY", 0)));
        assertNull(adjusted.categories().get(HealthRule.Category.OBSERVABILITY).score());
        assertEquals(HealthRule.Status.DISABLED, rule(adjusted, "TELEMETRY").status());
        assertNull(
                audit.audit(UUID.randomUUID(), ArchitectureGraph.empty(), DEFAULT)
                        .overall()
                        .score());
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        audit.audit(
                                UUID.randomUUID(),
                                g,
                                new HealthAuditor.Settings(
                                        null, null, null, null, Map.of("TYPO", 2))));
    }
}
