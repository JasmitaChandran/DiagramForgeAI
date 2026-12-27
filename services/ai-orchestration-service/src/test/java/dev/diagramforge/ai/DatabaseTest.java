package dev.diagramforge.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@EnabledIfSystemProperty(named = "withDocker", matches = "true")
class DatabaseTest {

    @Test
    void migratesAnEmptyDatabase() {
        var image = DockerImageName.parse("pgvector/pgvector:0.8.2-pg17"
                + "@sha256:feb68f4f15446397d8cac7f4fe48fe4586de83160d1fc48b46283312d1a33966")
                .asCompatibleSubstituteFor("postgres");
        try (var postgres = new PostgreSQLContainer(image)
                .withPassword(UUID.randomUUID().toString())) {
            postgres.start();
            try (var app = new SpringApplicationBuilder(AiOrchestrationApplication.class)
                    .profiles("postgres")
                    .run("--server.port=0", "--spring.datasource.url=" + postgres.getJdbcUrl(),
                            "--spring.datasource.username=" + postgres.getUsername(),
                            "--spring.datasource.password=" + postgres.getPassword())) {
                var jdbc = app.getBean(JdbcTemplate.class);
                UUID id = UUID.randomUUID();
                jdbc.update("""
                        insert into ai.jobs(id, project_id, owner_id, kind, state, correlation_id)
                        values (?, ?, ?, 'ANALYSIS','QUEUED',?)
                        """, id, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID().toString());
                jdbc.update("update ai.jobs set state='RUNNING' where id=?", id);
                assertEquals(java.util.List.of("QUEUED", "RUNNING"), jdbc.queryForList(
                        "select state from ai.job_progress where job_id=? order by seq", String.class, id));
                assertEquals(1, jdbc.queryForObject(
                        "SELECT count(*) FROM information_schema.schemata WHERE schema_name = 'ai'",
                        Integer.class));
                assertEquals(1, jdbc.queryForObject(
                        "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
                        Integer.class));
            }
        }
    }
}
