package dev.diagramforge.ai;

import static dev.diagramforge.platform.Event.Type.*;

import dev.diagramforge.platform.Outbox;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/**
 * The Rabbit inbox commits READY before any inference. No row lock or DB connection spans a model
 * call.
 */
@Component
@Profile("platform")
class GenerationWorker {
    private final JdbcClient db;
    private final io.micrometer.core.instrument.Timer latency;
    private final DraftGenerator generator;
    private final Outbox outbox;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;

    GenerationWorker(
            JdbcClient db,
            DraftGenerator generator,
            Outbox outbox,
            TransactionTemplate transactions,
            ObjectMapper json,
            io.micrometer.core.instrument.MeterRegistry metrics) {
        this.latency = metrics.timer("diagramforge.generation");
        this.db = db;
        this.generator = generator;
        this.outbox = outbox;
        this.transactions = transactions;
        this.json = json;
    }

    record Work(UUID id, UUID project, String correlation, Proposal.Input input) {}

    @Scheduled(fixedDelay = 500)
    void next() {
        db.sql(
                        """
update ai.jobs set stage='STARTING',updated_at=clock_timestamp()
where id=(select id from ai.jobs where state='RUNNING' and stage='READY'
    and kind='GENERATION' order by created_at limit 1 for update skip locked)
returning id,project_id,correlation_id,prompt,coalesce(style,'AUTO'),context::text
""")
                .query(
                        (r, n) ->
                                new Work(
                                        r.getObject(1, UUID.class),
                                        r.getObject(2, UUID.class),
                                        r.getString(3),
                                        new Proposal.Input(
                                                r.getString(4),
                                                Proposal.Style.valueOf(r.getString(5)),
                                                r.getString(6) == null
                                                        ? Proposal.Context.empty("NO_MATCH")
                                                        : json.readValue(
                                                                r.getString(6),
                                                                Proposal.Context.class))))
                .optional()
                .ifPresent(
                        work -> {
                            var draft =
                                    latency.record(
                                            () ->
                                                    generator.generate(
                                                            work.input(),
                                                            stage -> progress(work.id(), stage)));
                            transactions.executeWithoutResult(tx -> complete(work, draft));
                        });
    }

    private void progress(UUID id, String stage) {
        boolean running =
                stage == null
                        ? db.sql(
                                        "select exists(select 1 from ai.jobs where id=? and"
                                                + " state='RUNNING')")
                                .param(id)
                                .query(Boolean.class)
                                .single()
                        : db.sql(
                                                "update ai.jobs set stage=?,"
                                                    + " updated_at=clock_timestamp() where id=? and"
                                                    + " state='RUNNING'")
                                        .params(stage, id)
                                        .update()
                                == 1;
        if (!running) throw new CancellationException();
    }

    private void complete(Work work, DraftGenerator.Draft draft) {
        Object result =
                draft.decision() != null
                        ? draft.decision()
                        : draft.explanation() != null
                                ? draft.explanation()
                                : draft.plan() != null
                                        ? draft.plan()
                                        : draft.review() == null ? draft.result() : draft.review();
        int changed =
                db.sql(
                                """
update ai.jobs set state=?,stage=null,prompt=null,context=null,result=cast(? as jsonb),
    failure=?,diagnostics=cast(? as jsonb),updated_at=clock_timestamp() where id=? and state='RUNNING'
""")
                        .params(
                                result == null ? "FAILED" : "SUCCEEDED",
                                result == null ? null : json.writeValueAsString(result),
                                draft.failure(),
                                draft.diagnostics().isEmpty()
                                        ? null
                                        : json.writeValueAsString(draft.diagnostics()),
                                work.id())
                        .update();
        if (changed == 0) return; // Cancellation or expiry won the race.
        if (result == null)
            outbox.append(
                    ArchitectureGenerationFailed,
                    work.project(),
                    work.correlation(),
                    Map.of("jobId", work.id(), "code", draft.failure()));
        else
            outbox.append(
                    ArchitectureGenerationCompleted,
                    work.project(),
                    work.correlation(),
                    Map.of("jobId", work.id(), "result", projection(draft)));
    }

    private Map<String, ?> projection(DraftGenerator.Draft draft) {
        if (draft.result() != null) return draft.result().graph().projection();
        if (draft.review() != null)
            return Map.of("nodes", draft.review().target().brokers(), "edges", java.util.List.of());
        if (draft.decision() != null)
            return Map.of(
                    "nodes",
                    java.util.List.of(draft.decision().target().nodeId()),
                    "edges",
                    List.of());
        UUID target =
                draft.explanation() != null
                        ? draft.explanation().source().node()
                        : draft.plan().targetId();
        return Map.of("nodes", java.util.List.of(target), "edges", java.util.List.of());
    }
}
