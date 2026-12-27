package dev.diagramforge.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

@EnabledIfSystemProperty(named = "withDocker", matches = "true")
class DatabaseTest {

    @Test
    void migratesAnEmptyDatabase() {
        var image =
                DockerImageName.parse(
                                "pgvector/pgvector:0.8.2-pg17"
                                    + "@sha256:feb68f4f15446397d8cac7f4fe48fe4586de83160d1fc48b46283312d1a33966")
                        .asCompatibleSubstituteFor("postgres");
        try (var postgres =
                new PostgreSQLContainer(image).withPassword(UUID.randomUUID().toString())) {
            postgres.start();
            try (var app =
                    new SpringApplicationBuilder(AiOrchestrationApplication.class)
                            .profiles("postgres")
                            .run(
                                    "--server.port=0",
                                    "--spring.datasource.url=" + postgres.getJdbcUrl(),
                                    "--spring.datasource.username=" + postgres.getUsername(),
                                    "--spring.datasource.password=" + postgres.getPassword())) {
                var jdbc = app.getBean(JdbcTemplate.class);
                UUID id = UUID.randomUUID();
                jdbc.update(
                        """
                        insert into ai.jobs(id, project_id, owner_id, kind, state, correlation_id)
                        values (?, ?, ?, 'ANALYSIS','QUEUED',?)
                        """,
                        id,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID().toString());
                jdbc.update("update ai.jobs set state='RUNNING' where id=?", id);
                assertEquals(
                        java.util.List.of("QUEUED", "RUNNING"),
                        jdbc.queryForList(
                                "select state from ai.job_progress where job_id=? order by seq",
                                String.class,
                                id));
                assertEquals(
                        1,
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.schemata WHERE schema_name"
                                    + " = 'ai'",
                                Integer.class));
                assertEquals(
                        1,
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND"
                                    + " success",
                                Integer.class));
                var db = org.springframework.jdbc.core.simple.JdbcClient.create(jdbc);
                var json = app.getBean(tools.jackson.databind.ObjectMapper.class);
                var outbox = new dev.diagramforge.platform.Outbox(db, json);
                var store = new JobStore(db, outbox, json, 8);
                var generator = mock(DraftGenerator.class);
                var issue =
                        new DraftIssue(
                                "GENERATION",
                                2,
                                DraftIssue.Code.MISSING_ENDPOINT,
                                "$.edges[0].to",
                                "The connection refers to a missing component.");
                when(generator.generate(any(), any()))
                        .thenReturn(
                                new DraftGenerator.Draft(
                                        null,
                                        "INVALID_DRAFT",
                                        null,
                                        null,
                                        null,
                                        null,
                                        java.util.List.of(issue)));
                var worker =
                        new GenerationWorker(
                                db,
                                generator,
                                outbox,
                                app.getBean(
                                        org.springframework.transaction.support.TransactionTemplate
                                                .class),
                                json,
                                new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
                var project = UUID.randomUUID();
                var owner = UUID.randomUUID();
                var job = UUID.randomUUID();
                jdbc.update(
                        """
insert into ai.jobs(id,project_id,owner_id,kind,state,correlation_id,stage,prompt,context)
values (?,?,?,'GENERATION','RUNNING',?,'READY','private','{"status":"NO_MATCH","sources":[]}')
""",
                        job,
                        project,
                        owner,
                        UUID.randomUUID().toString());
                worker.next();
                var failure = store.get(project, owner, job);
                assertEquals("FAILED", failure.state());
                assertEquals("INVALID_DRAFT", failure.failure());
                assertEquals(issue, failure.diagnostics()[0]);
                assertNull(failure.result());
                assertEquals(
                        true,
                        jdbc.queryForObject(
                                "select prompt is null and context is null from ai.jobs where id=?",
                                Boolean.class,
                                job));
                assertThrows(
                        org.springframework.web.server.ResponseStatusException.class,
                        () -> store.get(project, UUID.randomUUID(), job));
                var event =
                        json.readTree(
                                jdbc.queryForObject(
                                        "select body::text from event_outbox", String.class));
                assertEquals(2, event.path("payload").size());
                assertEquals("INVALID_DRAFT", event.at("/payload/code").asString());
                assertEquals(job.toString(), event.at("/payload/jobId").asString());
            }
        }
    }
}
