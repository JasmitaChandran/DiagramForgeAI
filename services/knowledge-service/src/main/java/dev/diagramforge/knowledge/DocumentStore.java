package dev.diagramforge.knowledge;

import dev.diagramforge.knowledge.Documents.*;
import dev.diagramforge.platform.*;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
@Profile("platform")
class DocumentStore implements EventHandler {
    private final JdbcClient db;
    private final Outbox outbox;

    DocumentStore(JdbcClient db, Outbox outbox) {
        this.db = db;
        this.outbox = outbox;
    }

    @Transactional
    public Document create(
            Scope scope, String title, String filename, byte[] bytes, String initialText) {
        String hash = Chunker.hash(bytes);
        // Serialize version allocation and duplicate checks for this project, including parallel
        // uploads.
        db.sql("select pg_advisory_xact_lock(?)")
                .param(scope.project().getLeastSignificantBits())
                .query((rs, n) -> true)
                .single();
        var duplicate =
                db.sql(
                                """
select id from knowledge.documents where project_id=? and owner_id=? and content_hash=?
order by created_at limit 1
""")
                        .params(scope.project(), scope.owner(), hash)
                        .query(UUID.class)
                        .optional();
        if (duplicate.isPresent()) return read(scope, duplicate.get());
        var id = UUID.randomUUID();
        db.sql(
                        """
insert into knowledge.documents(id,project_id,owner_id,title,filename,content,state,original,content_hash,revision)
select ?,?,?,?,?,?,'QUEUED',?,?,coalesce(max(revision),0)+1 from knowledge.documents
where project_id=? and owner_id=? and filename=?
""")
                .params(
                        id,
                        scope.project(),
                        scope.owner(),
                        title,
                        filename,
                        initialText,
                        bytes,
                        hash,
                        scope.project(),
                        scope.owner(),
                        filename)
                .update();
        queue(scope.project(), id, RequestContext.id());
        return read(scope, id);
    }

    private void queue(UUID project, UUID id, String cid) {
        db.sql(
                        """
update knowledge.documents set state='QUEUED',failure=null,stage='WAITING',correlation=?,
submitted_at=clock_timestamp(),attempt=?,indexed_at=null,model_version=null where id=?
""")
                .params(cid, UUID.randomUUID(), id)
                .update();
        outbox.append(Event.Type.DocumentUploaded, project, cid, Map.of("documentId", id));
    }

    @Transactional
    public Document reindex(Scope scope, UUID id) {
        read(scope, id);
        if (db.sql(
                        """
select state from knowledge.documents where id=? and owner_id=? and project_id=? for update
""")
                .params(id, scope.owner(), scope.project())
                .query(String.class)
                .optional()
                .orElse("QUEUED")
                .equals("QUEUED")) throw new ResponseStatusException(HttpStatus.CONFLICT);
        queue(scope.project(), id, RequestContext.id());
        return read(scope, id);
    }

    List<Summary> list(Scope scope, int offset) {
        return db.sql(
                        """
select id,title,state from knowledge.documents where project_id=? and owner_id=?
order by created_at desc,id limit 100 offset ?
""")
                .params(scope.project(), scope.owner(), offset)
                .query(Summary.class)
                .list();
    }

    Document read(Scope scope, UUID id) {
        return db.sql(
                        """
select id,project_id,title,content,state,filename,revision,content_hash,model_version,indexed_at,
  stage,failure,(select count(*) from knowledge.chunks where document_id=d.id)::int chunks
from knowledge.documents d where id=? and project_id=? and owner_id=?
""")
                .params(id, scope.project(), scope.owner())
                .query(Document.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    void remove(Scope scope, UUID id) {
        if (db.sql("delete from knowledge.documents where id=? and project_id=? and owner_id=?")
                        .params(id, scope.project(), scope.owner())
                        .update()
                != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    List<DecisionHit> decisions(Scope scope, DecisionSearch search) {
        // Tokenize untrusted input as plain text. The tsquery operators are generated locally.
        return db.sql(
                        """
with q as (select to_tsquery('simple',coalesce(string_agg(quote_literal(word),' | '),'')) query
      from unnest(tsvector_to_array(to_tsvector('simple',?))) word)
select architecture_id,decision_id,version_id,revision,title,left(body,400) excerpt
from knowledge.decisions cross join q
where project_id=? and owner_id=? and active and (cast(? as uuid) is null or architecture_id=?)
and (? or terms @@ query)
order by ts_rank(terms,query) desc,revision desc,architecture_id,decision_id limit ?
""")
                .param(search.query())
                .param(scope.project())
                .param(scope.owner())
                .param(search.architectureId())
                .param(search.architectureId())
                .param(search.query().isBlank())
                .param(search.topK())
                .query(DecisionHit.class)
                .list();
    }

    @Override
    public void receive(Event event) {
        if (event.eventType() == Event.Type.ArchitectureDecisionChanged) {
            var p = event.payload();
            if (!p.path("active").isBoolean()
                    || !p.path("revision").isIntegralNumber()
                    || !p.path("title").isString()
                    || !p.path("text").isString())
                throw new IllegalArgumentException("Invalid decision event");
            boolean active = p.path("active").asBoolean();
            db.sql(
                            """
insert into knowledge.decisions(project_id,owner_id,architecture_id,decision_id,version_id,revision,active,title,body)
values(?,?,?,?,?,?,?,?,?)
on conflict(project_id,owner_id,architecture_id,decision_id) do update set
version_id=excluded.version_id,revision=excluded.revision,active=excluded.active,title=excluded.title,body=excluded.body
where decisions.revision<excluded.revision
""")
                    .params(
                            event.projectId(),
                            event.id("ownerId"),
                            event.id("architectureId"),
                            event.id("decisionId"),
                            event.id("versionId"),
                            p.path("revision").asLong(),
                            active,
                            active ? p.path("title").asString() : "",
                            active ? p.path("text").asString() : "")
                    .update();
            return;
        }
        db.sql(
                        """
update knowledge.documents set stage='READY' where id=? and project_id=? and stage='WAITING'
and correlation=? and state='QUEUED'
""")
                .params(event.id("documentId"), event.projectId(), event.correlationId())
                .update();
    }

    @Override
    public void deliveryFinished(Event event, boolean confirmed) {
        if (!confirmed && event.eventType() == Event.Type.DocumentUploaded) {
            int changed =
                    db.sql(
                                    """
update knowledge.documents set state='FAILED',stage=null,failure='DELIVERY_FAILED'
where id=? and project_id=? and correlation=? and stage='WAITING'
""")
                            .params(
                                    event.id("documentId"),
                                    event.projectId(),
                                    event.correlationId())
                            .update();
            if (changed == 1)
                failed(
                        event.projectId(),
                        event.id("documentId"),
                        event.correlationId(),
                        "DELIVERY_FAILED");
        }
    }

    void failed(UUID project, UUID id, String cid, String code) {
        outbox.append(
                Event.Type.DocumentIndexingFailed,
                project,
                cid,
                Map.of("documentId", id, "code", code));
    }

    @Scheduled(fixedDelay = 30000)
    @Transactional
    public void maintain() {
        db.sql(
                        "select id,project_id from knowledge.documents where stage='LEGACY' limit 8"
                                + " for update skip locked")
                .query(
                        (r, n) ->
                                new UUID[] {r.getObject(1, UUID.class), r.getObject(2, UUID.class)})
                .list()
                .forEach(row -> queue(row[1], row[0], UUID.randomUUID().toString()));
        db.sql(
                        """
update knowledge.documents set state='FAILED',failure='INDEX_TIMEOUT',stage=null
where state='QUEUED' and submitted_at < now()-interval '10 minutes' and attempt is not null
returning id,project_id,correlation
""")
                .query(
                        (rs, n) ->
                                new Expired(
                                        rs.getObject(1, UUID.class),
                                        rs.getObject(2, UUID.class),
                                        rs.getString(3)))
                .list()
                .forEach(r -> failed(r.project, r.id, r.cid, "INDEX_TIMEOUT"));
    }

    private record Expired(UUID id, UUID project, String cid) {}
}
