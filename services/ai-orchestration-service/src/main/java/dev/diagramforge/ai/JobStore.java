package dev.diagramforge.ai;

import dev.diagramforge.platform.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static dev.diagramforge.platform.Event.Type.*;

@Service
@Profile("platform")
class JobStore implements EventHandler {
    private final JdbcClient db;
    private final Outbox outbox;
    private final ObjectMapper json;
    private final int capacity;

    JobStore(JdbcClient db, Outbox outbox, ObjectMapper json,
             @org.springframework.beans.factory.annotation.Value("${GENERATION_CAPACITY:8}") int capacity) {
        if (capacity < 1 || capacity > 128) throw new IllegalArgumentException("Invalid generation capacity");
        this.capacity = capacity;
        this.db = db;
        this.outbox = outbox;
        this.json = json;
    }

    record Progress(long seq, String state, Instant changedAt, String stage) {
        boolean terminal() { return state.equals("SUCCEEDED") || state.equals("FAILED") || state.equals("CANCELLED"); }
    }

    @Transactional
    public Jobs.Job submit(UUID project, UUID owner, Jobs.Request request, Proposal.Context context) {
        if (request.kind() == Jobs.Kind.GENERATION) {
            // Serialize admission across replicas under READ COMMITTED. Release on commit or rollback.
            db.sql("select pg_advisory_xact_lock(7421, 1)").query((rs, n) -> true).single();
            int active = db.sql("""
                select count(*) from ai.jobs where kind='GENERATION' and state in ('QUEUED','RUNNING')
                """).query(Integer.class).single();
            if (active >= capacity) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        var id = UUID.randomUUID();
        String correlation = RequestContext.id();
        db.sql("""
                insert into ai.jobs(id,project_id,owner_id,kind,correlation_id,state,prompt,style,context)
                values(?,?,?,?,?,'QUEUED',?,?,cast(? as jsonb))
                """).params(id, project, owner, request.kind().name(), correlation, request.prompt(),
                        request.style() == null ? null : request.style().name(),
                        context == null ? null : json.writeValueAsString(context)).update();
        if (request.kind() == Jobs.Kind.ANALYSIS) {
            outbox.append(ArchitectureAnalysisRequested, project, correlation,
                    Map.of("jobId", id, "ownerId", owner, "versionId", request.versionId()));
        } else {
            outbox.append(ArchitectureGenerationRequested, project, correlation, Map.of("jobId", id));
        }
        return get(project, owner, id);
    }

    Jobs.Job get(UUID project, UUID owner, UUID id) {
        return db.sql("""
                select kind,state,result::text,failure,correlation_id,created_at,updated_at,diagnostics::text from ai.jobs
                where id=? and project_id=? and owner_id=?
                """).params(id, project, owner).query((row, n) -> new Jobs.Job(id, project,
                row.getString(1), row.getString(2), row.getString(3) == null ? null : json.readTree(row.getString(3)),
                row.getString(4), row.getString(5), row.getTimestamp(6).toInstant(), row.getTimestamp(7).toInstant(),
                row.getString(8) == null ? null : json.readValue(row.getString(8), DraftIssue[].class)))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    List<Progress> progress(UUID job, long after) {
        return db.sql("select seq,state,changed_at,stage from ai.job_progress where job_id=? and seq>? order by seq")
                .params(job, after).query((rs, n) -> new Progress(rs.getLong(1), rs.getString(2),
                        rs.getTimestamp(3).toInstant(), rs.getString(4))).list();
    }

    @Override
    public void deliveryFinished(Event event, boolean confirmed) {
        if (event.eventType() == ArchitectureAnalysisRequested || event.eventType() == ArchitectureGenerationRequested) {
            if (confirmed) markRunning(event);
            else finish(event, null, "DELIVERY_FAILED");
        }
    }

    @Override
    public void receive(Event event) {
        if (event.eventType() == ArchitectureVersionCreated) return; // Only the receipt is retained.
        // A fast worker can return before the requesting publisher commits its confirmation.
        markRunning(event);
        switch (event.eventType()) {
            case ArchitectureGenerationRequested -> db.sql("""
                    update ai.jobs set stage='READY', updated_at=clock_timestamp()
                    where id=? and project_id=? and correlation_id=? and kind='GENERATION'
                    and state='RUNNING' and prompt is not null and stage is null
                    """).params(event.id("jobId"), event.projectId(), event.correlationId()).update();
            case ArchitectureAnalysisCompleted, ArchitectureGenerationCompleted -> {
                var result = event.payload().required("result");
                if (!result.isObject()) throw new IllegalArgumentException("Invalid result");
                if (event.eventType() == ArchitectureGenerationCompleted) validateProjection(result);
                finish(event, result, null);
            }
            case ArchitectureAnalysisFailed, ArchitectureGenerationFailed -> {
                String code = event.payload().path("code").asString("");
                if (!code.matches("[A-Z_]{1,50}")) throw new IllegalArgumentException("Invalid failure code");
                finish(event, null, code);
            }
            default -> throw new IllegalArgumentException("Unexpected event type");
        }
    }

    // The v1 event still carries only a compact projection. Accept pre-upgrade in-flight results.
    static void validateProjection(JsonNode draft) {
        var nodes = draft.path("nodes");
        var edges = draft.path("edges");
        if (draft.size() != 2 || !nodes.isArray() || !edges.isArray()
                || nodes.isEmpty() || nodes.size() > 100 || edges.size() > 300)
            throw new IllegalArgumentException("Invalid projection");
        var ids = new java.util.HashSet<String>();
        for (var node : nodes)
            if (!node.isString() || !node.asString().matches("[A-Za-z0-9_.-]{1,64}") || !ids.add(node.asString()))
                throw new IllegalArgumentException("Invalid node");
        for (var edge : edges)
            if (edge.size() != 2 || !edge.path("from").isString() || !edge.path("to").isString()
                    || !ids.contains(edge.path("from").asString()) || !ids.contains(edge.path("to").asString()))
                throw new IllegalArgumentException("Invalid edge");
    }

    @Transactional
    public Jobs.Job cancel(UUID project, UUID owner, UUID id) {
        db.sql("""
                update ai.jobs set state='CANCELLED',stage=null,prompt=null,context=null,updated_at=clock_timestamp()
                where id=? and project_id=? and owner_id=? and kind='GENERATION' and state in ('QUEUED','RUNNING')
                """).params(id, project, owner).update();
        var job = get(project, owner, id);
        if (!job.state().equals("CANCELLED")) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return job;
    }

    private String kind(Event event) {
        return event.eventType().name().startsWith("ArchitectureAnalysis") ? "ANALYSIS" : "GENERATION";
    }

    private void markRunning(Event event) {
        db.sql("""
                update ai.jobs set state='RUNNING',updated_at=clock_timestamp()
                where id=? and project_id=? and correlation_id=? and kind=? and state='QUEUED'
                """).params(event.id("jobId"), event.projectId(), event.correlationId(), kind(event)).update();
    }

    private void finish(Event event, JsonNode result, String failure) {
        db.sql("""
                update ai.jobs set state=?, result=cast(? as jsonb),failure=?,prompt=null,context=null,stage=null,updated_at=clock_timestamp()
                where id=? and project_id=? and correlation_id=? and kind=? and state in ('QUEUED','RUNNING')
                  and (kind='ANALYSIS' or prompt is null or ?='DELIVERY_FAILED')
                """).params(failure == null ? "SUCCEEDED" : "FAILED", result == null ? null : result.toString(),
                        failure, event.id("jobId"), event.projectId(), event.correlationId(), kind(event), failure).update();
    }

    @Scheduled(fixedDelay = 30000)
    void expire() {
        db.sql("""
                update ai.jobs set state='FAILED',failure='DEADLINE_EXCEEDED',prompt=null,context=null,stage=null,updated_at=clock_timestamp()
                where state in ('QUEUED','RUNNING') and created_at < now() - interval '5 minutes'
                """).update();
    }
}
