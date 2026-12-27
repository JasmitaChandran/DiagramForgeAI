package dev.diagramforge.ai;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

@Component
@Profile("platform")
class JobMetrics {
    private final JdbcClient db;
    private final AtomicInteger active;
    private final AtomicInteger failed;

    JobMetrics(JdbcClient db, MeterRegistry registry) {
        this.db = db;
        active = registry.gauge("diagramforge.generation.active", new AtomicInteger());
        failed = registry.gauge("diagramforge.jobs.failed.hour", new AtomicInteger());
    }

    // Sample durable counts independently of scrapes. No user/project labels or failed job content.
    @Scheduled(fixedDelay = 15000)
    void sample() {
        active.set(
                db.sql(
                                "select count(*) from ai.jobs where state in ('QUEUED','RUNNING')"
                                    + " and kind='GENERATION'")
                        .query(Integer.class)
                        .single());
        failed.set(
                db.sql(
                                "select count(*) from ai.jobs where state='FAILED' and updated_at"
                                    + " >= now()-interval '1 hour'")
                        .query(Integer.class)
                        .single());
    }
}
