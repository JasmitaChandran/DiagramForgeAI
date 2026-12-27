package dev.diagramforge.architecture;

import static dev.diagramforge.architecture.GraphValidatorTest.*;

import static org.junit.jupiter.api.Assertions.*;

import dev.diagramforge.architecture.GraphStore.Scope;
import dev.diagramforge.platform.Outbox;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.concurrent.*;

@EnabledIfSystemProperty(named = "withDocker", matches = "true")
class GraphPersistenceTest {
    private static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(
                            DockerImageName.parse(
                                            "pgvector/pgvector:0.8.2-pg17"
                                                + "@sha256:feb68f4f15446397d8cac7f4fe48fe4586de83160d1fc48b46283312d1a33966")
                                    .asCompatibleSubstituteFor("postgres"))
                    .withPassword(UUID.randomUUID().toString());
    private static ConfigurableApplicationContext app;
    private static GraphStore store;
    private static JdbcClient db;
    private Scope scope;

    // Exercise the real transactional proxies without starting a broker or publishing test commits.
    static class Persistence {
        @Bean
        ChangeStore changes(
                JdbcClient db,
                ObjectMapper json,
                GraphStore graphs,
                PatchCompiler compiler,
                GraphPatch.Engine engine,
                ImpactAnalyzer analyzer,
                jakarta.validation.Validator validator) {
            return new ChangeStore(db, json, graphs, compiler, engine, analyzer, validator);
        }

        @Bean
        Revisions revisions(
                GraphStore store, GraphHistory history, JdbcClient db, ObjectMapper json) {
            return new Revisions(store, history, db, json);
        }

        @Bean
        Outbox outbox(JdbcClient jdbc, ObjectMapper mapper) {
            return new Outbox(jdbc, mapper);
        }

        @Bean
        GraphStore graphStore(
                JdbcClient jdbc, ObjectMapper mapper, GraphValidator validator, Outbox outbox) {
            return new GraphStore(jdbc, mapper, validator, outbox);
        }
    }

    @BeforeAll
    static void start() {
        postgres.start();
        app =
                new SpringApplicationBuilder(ArchitectureApplication.class, Persistence.class)
                        .profiles("postgres")
                        .run(
                                "--server.port=0",
                                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                                "--spring.datasource.username=" + postgres.getUsername(),
                                "--spring.datasource.password=" + postgres.getPassword());
        store = app.getBean(GraphStore.class);
        db = app.getBean(JdbcClient.class);
    }

    @AfterAll
    static void stop() {
        if (app != null) app.close();
        postgres.close();
    }

    @BeforeEach
    void seed() {
        scope = project();
    }

    private static Scope project() {
        var scope = new Scope(UUID.randomUUID(), UUID.randomUUID());
        db.sql("insert into architecture.users(id,email,password_hash) values(?,?,?)")
                .params(
                        scope.owner(),
                        scope.owner() + "@example.invalid",
                        UUID.randomUUID().toString())
                .update();
        db.sql("insert into architecture.projects(id,owner_id,name) values(?,?,?)")
                .params(scope.project(), scope.owner(), "Test")
                .update();
        return scope;
    }

    @Test
    void approvalIsAtomicAndStaleOrRejectedProposalsNeverAdvanceTheHead() throws Exception {
        var storeChanges = app.getBean(ChangeStore.class);
        var a = store.create(scope, "Patch", "", GraphPatchTest.chain());
        var plan = GraphPatchTest.plan(a, GraphPatch.Action.ADD_CACHE, node(2).id(), null, "Redis");
        var job = UUID.randomUUID();
        var review = storeChanges.open(scope, a.id(), job, plan);
        assertEquals(review, storeChanges.open(scope, a.id(), job, plan));
        var stale = storeChanges.open(scope, a.id(), UUID.randomUUID(), plan);
        var rejected = storeChanges.open(scope, a.id(), UUID.randomUUID(), plan);
        storeChanges.reject(scope, a.id(), rejected.proposal().id());
        assertThrows(
                ResponseStatusException.class,
                () ->
                        storeChanges.accept(
                                scope, a.id(), rejected.proposal().id(), rejected.selected()));
        assertMissing(() -> storeChanges.accept(project(), a.id(), job, review.selected()));
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        storeChanges.accept(
                                scope, a.id(), job, List.of(review.selected().getLast())));
        assertEquals(a, store.read(scope, a.id()));
        var barrier = new CyclicBarrier(2);
        Callable<Integer> accept =
                () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        storeChanges.accept(scope, a.id(), job, review.selected());
                        return 200;
                    } catch (ResponseStatusException conflict) {
                        return conflict.getStatusCode().value();
                    }
                };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var x = pool.submit(accept);
            var y = pool.submit(accept);
            assertEquals(
                    Set.of(200, 409),
                    Set.of(x.get(20, TimeUnit.SECONDS), y.get(20, TimeUnit.SECONDS)));
        }
        assertEquals(
                409,
                assertThrows(
                                ResponseStatusException.class,
                                () ->
                                        storeChanges.accept(
                                                scope,
                                                a.id(),
                                                stale.proposal().id(),
                                                stale.selected()))
                        .getStatusCode()
                        .value());
        assertEquals(
                409,
                assertThrows(
                                ResponseStatusException.class,
                                () -> storeChanges.open(scope, a.id(), UUID.randomUUID(), plan))
                        .getStatusCode()
                        .value());
        assertEquals(review.after(), store.read(scope, a.id()).version().graph());
        assertEquals(a.version(), store.history(scope, a.id(), a.version().id()));
        assertEquals(
                2,
                db.sql(
                                "select count(*) from event_outbox where body->>'projectId'=? and"
                                        + " body->>'eventType'='ArchitectureVersionCreated'")
                        .param(scope.project().toString())
                        .query(Integer.class)
                        .single());
    }

    @Test
    void twoParentCommitsRestoreAndImmutabilityAtDatabaseBoundary() {
        var revisions = app.getBean(Revisions.class);
        var original = store.create(scope, "Checkout", "", graph());
        var id = original.id();
        var first = original.version().id();
        var fork = new Revisions.Fork("feature", first);
        assertMissing(() -> revisions.fork(project(), id, fork));
        revisions.fork(scope, id, fork);
        var target = store.update(scope, id, 0, "Checkout v2", null, g -> g);
        var side =
                store.commit(
                        scope,
                        id,
                        new GraphStore.Commit("feature", 0, "Remove node"),
                        null,
                        null,
                        g -> GraphEdits.node(g, node(1).id(), null),
                        null,
                        null);
        assertEquals(target, store.read(scope, id));
        var merge =
                new Revisions.Merge(
                        new GraphStore.Commit("main", 1, "Merge feature"),
                        "feature",
                        target.version().id(),
                        side.version().id(),
                        Map.of());
        assertEquals(first, revisions.preview(scope, id, merge).baseId());
        var applied = revisions.merge(scope, id, merge);
        assertEquals(target.version().id(), applied.version().parentId());
        assertEquals(side.version().id(), applied.version().mergeParentId());
        assertEquals("Checkout v2", applied.version().name());
        assertEquals(List.of(node(2)), applied.version().graph().nodes());
        assertThrows(ResponseStatusException.class, () -> revisions.merge(scope, id, merge));
        var restore =
                new Revisions.Restore(
                        new GraphStore.Commit("main", 2L, "Revert", "v3", "Rollback"), first);
        var restored = revisions.restore(scope, id, restore);
        assertEquals(first, restored.version().restoredFromId());
        assertEquals(applied.version().id(), restored.version().parentId());
        assertNotEquals(first, restored.version().id());
        assertEquals(graph(), restored.version().graph());
        assertThrows(ResponseStatusException.class, () -> revisions.restore(scope, id, restore));
        assertEquals(5, revisions.timeline(scope, id, 0).size());
        assertThrows(
                org.springframework.dao.DataAccessException.class,
                () ->
                        db.sql("update architecture.versions set name='rewrite' where id=?")
                                .param(first)
                                .update());
        assertEquals(original.version(), store.history(scope, id, first));
    }

    @Test
    void conflictingApprovalRequiresAcknowledgementAndRetiresOldDecisionInOneCommit() {
        var decisions = app.getBean(Revisions.class);
        var changes = app.getBean(ChangeStore.class);
        var old =
                new ArchitectureDecision(
                        UUID.randomUUID(),
                        "Avoid caching",
                        "No stale reads",
                        ArchitectureDecision.Status.ACCEPTED,
                        List.of(node(1).id()),
                        List.of());
        var a = store.create(scope, "Order", "", graph().withDecisions(List.of(old)));
        var plan = GraphPatchTest.plan(a, GraphPatch.Action.ADD_CACHE, node(1).id(), null, "Redis");
        var job = UUID.randomUUID();
        var review = changes.open(scope, a.id(), job, plan);
        assertEquals(old.id(), review.decisionConflicts().getFirst().decisionId());
        assertThrows(
                GraphErrors.Invalid.class,
                () -> changes.accept(scope, a.id(), job, review.selected()));
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        changes.accept(
                                scope,
                                a.id(),
                                job,
                                List.of(review.selected().getFirst()),
                                List.of(old.id())));
        assertEquals(a, store.read(scope, a.id()));
        var result = changes.accept(scope, a.id(), job, review.selected(), List.of(old.id()));
        var current =
                decisions.decisions(
                        scope, a.id(), "main", "", ArchitectureDecision.Status.ACCEPTED);
        assertEquals(1, current.size());
        assertEquals(List.of(old.id()), current.getFirst().supersedes());
        var revisions = decisions.revisions(scope, a.id(), old.id());
        assertEquals(old, revisions.getLast().decision());
        assertEquals(old.retire(), revisions.getFirst().decision());
        assertEquals(result.version().id(), revisions.getFirst().versionId());
        assertEquals(
                3,
                db.sql(
                                "select count(*) from event_outbox where body->>'projectId'=? and"
                                        + " body->>'eventType'='ArchitectureDecisionChanged'")
                        .param(scope.project().toString())
                        .query(Integer.class)
                        .single());
    }

    @Test
    void persistsLayoutAndEvidenceInIndependentVersions() {
        var original = store.create(scope, "Service", "Details", graph());
        var changed =
                store.update(
                        scope,
                        original.id(),
                        0,
                        "Changed",
                        null,
                        g -> GraphEdits.node(g, node(1).id(), null));
        assertEquals(
                original.version(),
                store.history(scope, original.id(), original.branch().headId()));
        assertEquals(original.version().id(), changed.version().parentId());
        assertEquals(graph(), original.version().graph());
        assertEquals(List.of(node(2)), store.read(scope, original.id()).version().graph().nodes());
        assertEquals(1, store.search(scope, "java", 0).size());
        assertEquals(0, store.search(scope, "%", 0).size());
    }

    @Test
    void rejectsCrossTenantAndCrossProjectPaths() {
        var original = store.create(scope, "Service", "", graph());
        var foreign = project();
        for (var denied : List.of(new Scope(scope.project(), foreign.owner()), foreign)) {
            assertMissing(() -> store.read(denied, original.id()));
            assertMissing(() -> store.delete(denied, original.id(), 0));
            assertMissing(() -> store.history(denied, original.id(), original.version().id()));
            assertMissing(() -> store.update(denied, original.id(), 0, "Other", "", g -> g));
        }
        assertMissing(() -> store.search(new Scope(scope.project(), foreign.owner()), "", 0));
        assertTrue(store.search(foreign, "", 0).isEmpty());
        assertEquals(original, store.read(scope, original.id()));
    }

    private static void assertMissing(org.junit.jupiter.api.function.Executable call) {
        assertEquals(
                404, assertThrows(ResponseStatusException.class, call).getStatusCode().value());
    }

    @Test
    void invalidImportRollsBackTheWholeAggregate() {
        assertThrows(
                GraphErrors.Invalid.class,
                () ->
                        store.create(
                                scope, "Fail", "", graph().withNodes(List.of(node(1), node(1)))));
        assertEquals(
                0,
                db.sql("select count(*) from architecture.architectures where project_id=?")
                        .param(scope.project())
                        .query(Integer.class)
                        .single());
    }

    @Test
    void twoConcurrentWritersProduceOneWinnerAndNoOrphanVersionsOrEvents() throws Exception {
        var architecture = store.create(scope, "A", "", graph());
        var barrier = new CyclicBarrier(2);
        Callable<Integer> writer =
                () -> {
                    try {
                        store.update(
                                scope,
                                architecture.id(),
                                0,
                                UUID.randomUUID().toString(),
                                "",
                                g -> {
                                    // Both writers have read revision zero before either commits.
                                    try {
                                        barrier.await(10, TimeUnit.SECONDS);
                                    } catch (Exception error) {
                                        throw new AssertionError(error);
                                    }
                                    return g;
                                });
                        return 200;
                    } catch (ResponseStatusException conflict) {
                        return conflict.getStatusCode().value();
                    }
                };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(writer);
            var second = pool.submit(writer);
            assertEquals(
                    Set.of(200, 409),
                    Set.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)));
        }
        assertEquals(1, store.read(scope, architecture.id()).branch().revision());
        assertEquals(
                2,
                db.sql("select count(*) from architecture.versions where architecture_id=?")
                        .param(architecture.id())
                        .query(Integer.class)
                        .single());
        assertEquals(
                2,
                db.sql("select count(*) from architecture.snapshots where project_id=?")
                        .param(scope.project())
                        .query(Integer.class)
                        .single());
        assertEquals(
                2,
                db.sql("select count(*) from event_outbox where body->>'projectId'=?")
                        .param(scope.project().toString())
                        .query(Integer.class)
                        .single());
    }
}
