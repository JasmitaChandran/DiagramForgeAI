package dev.diagramforge.knowledge;

import dev.diagramforge.platform.*;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;

@Component
@Profile("platform")
class IndexWorker {
    private final JdbcClient db;
    private final DocumentStore documents;
    private final Outbox outbox;
    private final TransactionTemplate tx;
    private final Chunker splitter;
    private final MiniLm model;

    IndexWorker(
            JdbcClient db,
            DocumentStore documents,
            Outbox outbox,
            TransactionTemplate tx,
            Chunker splitter,
            MiniLm model) {
        this.db = db;
        this.documents = documents;
        this.outbox = outbox;
        this.tx = tx;
        this.splitter = splitter;
        this.model = model;
    }

    record Work(
            UUID id,
            UUID projectId,
            UUID ownerId,
            String filename,
            byte[] original,
            UUID attempt,
            String correlation) {}

    @Scheduled(fixedDelay = 350)
    void poll() {
        db.sql(
                        """
                        update knowledge.documents set stage='EXTRACTING' where id=(
                          select id from knowledge.documents where state='QUEUED' and stage='READY'
                          order by submitted_at limit 1 for update skip locked)
                        returning id,project_id,owner_id,filename,original,attempt,correlation
                        """)
                .query(Work.class)
                .optional()
                .ifPresent(this::index);
    }

    private void index(Work work) {
        String code = "INVALID_DOCUMENT";
        try {
            var sections = Extraction.isolated(work.filename, work.original);
            var chunks = splitter.split(work.id, sections);
            if (db.sql(
                                    "update knowledge.documents set stage='INDEXING' where"
                                        + " attempt=? and id=? and state='QUEUED'")
                            .params(work.attempt, work.id)
                            .update()
                    != 1) return;
            code = "EMBEDDING_FAILED";
            List<String> vectors =
                    model.enabled
                            ? model.embed(chunks.stream().map(Chunker.Chunk::body).toList())
                            : Collections.nCopies(chunks.size(), null);
            code = "INDEX_FAILED";
            String text =
                    sections.stream()
                            .map(Extraction.Section::text)
                            .collect(Collectors.joining("\n\n"));
            tx.executeWithoutResult(status -> complete(work, chunks, text, vectors));
        } catch (Exception invalid) {
            String failure = code;
            tx.executeWithoutResult(
                    status -> {
                        if (db.sql(
                                                """
update knowledge.documents set state='FAILED',failure=?,stage=null
where id=? and attempt=? and state='QUEUED'
""")
                                        .params(failure, work.id, work.attempt)
                                        .update()
                                == 1)
                            documents.failed(work.projectId, work.id, work.correlation, failure);
                    });
        }
    }

    private void complete(
            Work work, List<Chunker.Chunk> chunks, String text, List<String> vectors) {
        String version = model.enabled ? MiniLm.VERSION : "LEXICAL";
        int changed =
                db.sql(
                                """
update knowledge.documents set state='INDEXED',indexed_at=now(),stage=null,model_version=?,
    content=?,search_vector=to_tsvector('simple',?) where id=? and attempt=? and state='QUEUED'
""")
                        .params(version, text, text, work.id, work.attempt)
                        .update();
        if (changed != 1) return;
        db.sql("delete from knowledge.chunks where document_id=?").param(work.id).update();
        for (int i = 0; i < chunks.size(); i++) {
            var c = chunks.get(i);
            db.sql(
                            """
insert into knowledge.chunks(id,document_id,project_id,owner_id,ordinal,page,section,body,
    hash,suspect,embedding,model_version)
values(?,?,?,?,?,?,?,?,?,?,cast(? as public.vector),?)
""")
                    .params(
                            c.id(),
                            work.id,
                            work.projectId,
                            work.ownerId,
                            i,
                            c.page(),
                            c.section(),
                            c.body(),
                            c.hash(),
                            c.suspect(),
                            vectors.get(i),
                            version)
                    .update();
        }
        outbox.append(
                Event.Type.DocumentIndexed,
                work.projectId,
                work.correlation,
                Map.of("documentId", work.id));
    }
}
