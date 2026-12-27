package dev.diagramforge.knowledge;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import dev.diagramforge.platform.Event;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.*;

@EnabledIfSystemProperty(named = "withDocker", matches = "true")
class DatabaseTest {

    private void verifyRecall(JdbcClient db, ObjectMapper json) {
        var store = new DocumentStore(db, new dev.diagramforge.platform.Outbox(db, json));
        var scope = new Documents.Scope(UUID.randomUUID(), UUID.randomUUID());
        UUID architecture = UUID.randomUUID(), decision = UUID.randomUUID();
        var query = new Documents.DecisionSearch(architecture, "Replace RabbitMQ with Kafka", 5);
        java.util.function.BiFunction<Integer, Boolean, Event> event =
                (revision, active) ->
                        new Event(
                                UUID.randomUUID(),
                                Event.Type.ArchitectureDecisionChanged,
                                1,
                                "revision-test",
                                scope.project(),
                                java.time.Instant.now(),
                                json.valueToTree(
                                        Map.of(
                                                "architectureId",
                                                architecture,
                                                "ownerId",
                                                scope.owner(),
                                                "decisionId",
                                                decision,
                                                "versionId",
                                                UUID.randomUUID(),
                                                "revision",
                                                revision,
                                                "active",
                                                active,
                                                "title",
                                                active ? "Use RabbitMQ" : "",
                                                "text",
                                                active ? "Simple work queues" : "")));
        store.receive(event.apply(3, true));
        store.receive(event.apply(3, true));
        assertEquals(
                List.of(decision),
                store.decisions(scope, query).stream()
                        .map(Documents.DecisionHit::decisionId)
                        .toList());
        assertEquals(
                List.of(),
                store.decisions(new Documents.Scope(scope.project(), UUID.randomUUID()), query));
        assertEquals(
                List.of(),
                store.decisions(new Documents.Scope(UUID.randomUUID(), scope.owner()), query));
        assertEquals(
                List.of(),
                store.decisions(scope, new Documents.DecisionSearch(UUID.randomUUID(), "", 10)));
        store.receive(event.apply(5, false));
        store.receive(event.apply(4, true));
        assertEquals(List.of(), store.decisions(scope, query));
        store.receive(event.apply(6, true));
        assertEquals(6, store.decisions(scope, query).getFirst().revision());
    }

    private void verifySearch(JdbcClient db, ObjectMapper json) {
        var registry = new SimpleMeterRegistry();
        var model =
                spy(
                        new MiniLm(
                                mock(org.springframework.ai.embedding.EmbeddingModel.class),
                                RestClient.builder(),
                                URI.create("http://127.0.0.1:11434"),
                                true,
                                registry, 0));
        try {
            float[] vector = new float[384];
            vector[0] = 1;
            String exact = MiniLm.vector(vector);
            doReturn(List.of(exact)).when(model).embed(anyList());
            var store = new DocumentStore(db, new dev.diagramforge.platform.Outbox(db, json));
            var scope = new Documents.Scope(UUID.randomUUID(), UUID.randomUUID());
            var search = new Retrieval(db, model, 5, registry);
            var doc = store.create(scope, "Order", "orders.md", new byte[] {1}, "Delivery");
            assertEquals(
                    doc.id(),
                    store.create(scope, "Copy", "duplicate.md", new byte[] {1}, "Delivery").id());
            db.sql("update knowledge.documents set state='INDEXED',stage=null where id=?")
                    .param(doc.id())
                    .update();
            UUID correct = UUID.randomUUID();
            for (int n = 0; n < 4; n++) {
                db.sql(
                                """
insert into knowledge.chunks(id,document_id,project_id,owner_id,ordinal,page,section,body,
hash,suspect,embedding,model_version) values(?,?,?,?,?,1,'Rules',?,?,?,cast(? as public.vector),?)
""")
                        .params(
                                n == 0 ? correct : UUID.randomUUID(),
                                doc.id(),
                                scope.project(),
                                scope.owner(),
                                n,
                                "Delivery number " + n,
                                "hash" + n,
                                n == 1,
                                n == 3 ? exact.replace("1.0", "-1.0") : exact,
                                n == 2 ? "different" : MiniLm.VERSION)
                        .update();
            }
            var q =
                    new Retrieval.Query(
                            "delivery",
                            Retrieval.Mode.SEMANTIC,
                            5,
                            500,
                            null,
                            "orders.md",
                            "rules",
                            1,
                            null,
                            false);
            var hits = search.search(scope, q).hits();
            assertEquals(List.of(correct), hits.stream().map(Retrieval.Hit::chunkId).toList());
            assertEquals("Delivery number 0", search.evidence(scope, doc.id(), correct).excerpt());
            for (var denied :
                    List.of(
                            new Documents.Scope(scope.project(), UUID.randomUUID()),
                            new Documents.Scope(UUID.randomUUID(), scope.owner()))) {
                assertTrue(search.search(denied, q).hits().isEmpty());
                assertThrows(
                        ResponseStatusException.class,
                        () -> search.evidence(denied, doc.id(), correct));
            }
            assertEquals(3, registry.get("diagramforge.retrieval").timer().count());
            var hybrid =
                    new Retrieval.Query(
                            "delivery",
                            Retrieval.Mode.HYBRID,
                            1,
                            500,
                            doc.id(),
                            null,
                            null,
                            null,
                            1,
                            true);
            assertEquals(correct, search.search(scope, hybrid).hits().getFirst().chunkId());
            doThrow(new IllegalStateException()).when(model).embed(anyList());
            assertEquals(Retrieval.Mode.LEXICAL, search.search(scope, hybrid).mode());
            assertThrows(ResponseStatusException.class, () -> search.search(scope, q));
            store.reindex(scope, doc.id());
            assertTrue(search.search(scope, hybrid).hits().isEmpty());
            assertThrows(ResponseStatusException.class, () -> store.reindex(scope, doc.id()));
            store.remove(scope, doc.id());
            assertEquals(
                    0,
                    db.sql("select count(*) from knowledge.chunks where document_id=?")
                            .param(doc.id())
                            .query(Integer.class)
                            .single());
            assertThrows(
                    ResponseStatusException.class, () -> search.evidence(scope, doc.id(), correct));
        } finally {
            model.stop();
            registry.close();
        }
    }

    @Test
    void migratesAnEmptyDatabase() {
        var image =
                DockerImageName.parse(
                                "pgvector/pgvector:0.8.2-pg17"
                                    + "@sha256:feb68f4f15446397d8cac7f4fe48fe4586de83160d1fc48b46283312d1a33966")
                        .asCompatibleSubstituteFor("postgres");
        try (var postgres =
                new PostgreSQLContainer(image)
                        .withPassword(UUID.randomUUID().toString())
                        .withInitScript("install-vector.sql")) {
            postgres.start();
            try (var app =
                    new SpringApplicationBuilder(KnowledgeApplication.class)
                            .profiles("postgres")
                            .run(
                                    "--server.port=0",
                                    "--spring.datasource.url=" + postgres.getJdbcUrl(),
                                    "--spring.datasource.username=" + postgres.getUsername(),
                                    "--spring.datasource.password=" + postgres.getPassword())) {
                var jdbc = app.getBean(JdbcTemplate.class);
                verifySearch(app.getBean(JdbcClient.class), app.getBean(ObjectMapper.class));
                verifyRecall(app.getBean(JdbcClient.class), app.getBean(ObjectMapper.class));
                assertEquals(
                        1,
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.schemata WHERE schema_name"
                                        + " = 'knowledge'",
                                Integer.class));
                assertEquals(
                        1,
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND"
                                        + " success",
                                Integer.class));
            }
        }
    }
}
