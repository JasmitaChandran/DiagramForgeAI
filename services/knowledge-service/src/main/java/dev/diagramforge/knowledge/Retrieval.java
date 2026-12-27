package dev.diagramforge.knowledge;

import dev.diagramforge.knowledge.Documents.Scope;

import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

@Service
@Profile("platform")
class Retrieval {
    enum Mode {
        LEXICAL,
        SEMANTIC,
        HYBRID
    }

    record Query(
            @NotBlank @Size(max = 4000) String query,
            Mode mode,
            @Min(1) @Max(20) Integer topK,
            @Min(224) @Max(10000) Integer budget,
            UUID documentId,
            @Size(max = 200) String filename,
            @Size(max = 200) String section,
            @Min(1) Integer page,
            @Min(1) Integer revision,
            Boolean rerank) {}

    record Hit(
            String key,
            UUID documentId,
            String documentRevision,
            UUID chunkId,
            String title,
            String filename,
            Integer page,
            String section,
            String excerpt,
            double score) {}

    record Result(Mode mode, long latencyMs, int characters, List<Hit> hits) {}

    record Row(
            UUID documentId,
            String documentRevision,
            UUID chunkId,
            String title,
            String filename,
            Integer page,
            String section,
            String excerpt,
            String hash,
            double score) {
        Hit hit(int rank, double value) {
            return new Hit(
                    "D" + rank,
                    documentId,
                    documentRevision,
                    chunkId,
                    title,
                    filename,
                    page,
                    section,
                    excerpt,
                    value);
        }
    }

    private static final String SELECT =
            """
select d.id document_id,d.revision::text document_revision,c.id chunk_id,d.title,d.filename,c.page,
  c.section,c.body excerpt,c.hash,
""";
    private static final String SCOPE =
            """
 from knowledge.chunks c join knowledge.documents d on d.id=c.document_id
 and d.project_id=c.project_id and d.owner_id=c.owner_id
 where c.project_id=:project and c.owner_id=:owner and d.state='INDEXED' and not c.suspect
""";
    private final JdbcClient db;
    private final MiniLm model;
    private final int defaultK;
    private final io.micrometer.core.instrument.MeterRegistry metrics;

    Retrieval(
            JdbcClient db,
            MiniLm model,
            @Value("${RETRIEVAL_TOP_K:5}") int defaultK,
            io.micrometer.core.instrument.MeterRegistry metrics) {
        this.metrics = metrics;
        this.db = db;
        this.model = model;
        if (defaultK < 1 || defaultK > 20) throw new IllegalArgumentException("Invalid top K");
        this.defaultK = defaultK;
    }

    Hit evidence(Scope scope, UUID id, UUID chunk) {
        return db.sql(SELECT + "0.0 score" + SCOPE + " and d.id=:id and c.id=:chunk")
                .param("project", scope.project())
                .param("owner", scope.owner())
                .param("id", id)
                .param("chunk", chunk)
                .query(Row.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND))
                .hit(1, 0);
    }

    private static final Set<String> STOP =
            Set.of(
                    "the",
                    "with",
                    "that",
                    "for",
                    "and",
                    "using",
                    "design",
                    "system",
                    "from",
                    "architecture",
                    "create",
                    "supports",
                    "this",
                    "into",
                    "should",
                    "must",
                    "have",
                    "what",
                    "does",
                    "how",
                    "are");

    static List<String> terms(String text) {
        return Pattern.compile("[\\p{L}\\p{N}]{2,48}")
                .matcher(text.toLowerCase(Locale.ROOT))
                .results()
                .map(MatchResult::group)
                .filter(s -> !STOP.contains(s))
                .distinct()
                .limit(40)
                .toList();
    }

    Result search(Scope scope, Query q) {
        return metrics.timer(
                        "diagramforge.retrieval", "mode", q.mode == null ? "HYBRID" : q.mode.name())
                .record(() -> retrieve(scope, q));
    }

    private Result retrieve(Scope scope, Query q) {
        long start = System.nanoTime();
        if (q.query.indexOf(0) >= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int k = q.topK == null ? defaultK : q.topK;
        var terms = terms(q.query);
        Mode mode = q.mode == null ? Mode.HYBRID : q.mode;
        Map<String, Object> params =
                new HashMap<>(
                        Map.of("project", scope.project(), "owner", scope.owner(), "limit", k * 5));
        String where = SCOPE;
        if (q.documentId != null) {
            where += " and d.id=:id";
            params.put("id", q.documentId);
        }
        if (q.filename != null) {
            where += " and d.filename=:file";
            params.put("file", q.filename);
        }
        if (q.section != null) {
            where += " and strpos(lower(c.section),lower(:section))>0";
            params.put("section", q.section);
        }
        if (q.page != null) {
            where += " and c.page=:page";
            params.put("page", q.page);
        }
        if (q.revision != null) {
            where += " and d.revision=:revision";
            params.put("revision", q.revision);
        }
        if (q.documentId == null && q.revision == null)
            where +=
                    """
 and not exists(select 1 from knowledge.documents newer where newer.project_id=d.project_id
 and newer.owner_id=d.owner_id and newer.filename=d.filename and newer.revision>d.revision)
""";
        var ranks = new ArrayList<List<Row>>();
        if (mode != Mode.SEMANTIC && !terms.isEmpty()) {
            String query = "to_tsquery('english',:keywords)";
            ranks.add(
                    db.sql(
                                    SELECT
                                            + "ts_rank_cd(c.terms,"
                                            + query
                                            + ") score"
                                            + where
                                            + " and c.terms @@ "
                                            + query
                                            + " order by score desc,c.id limit :limit")
                            .params(params)
                            .param("keywords", String.join(" | ", terms))
                            .query(Row.class)
                            .list());
        }
        if (mode != Mode.LEXICAL) {
            String filter = where + " and c.model_version=:model and c.embedding is not null";
            boolean available =
                    model.enabled
                            && db.sql("select exists(select 1 " + filter + ")")
                                    .params(params)
                                    .param("model", MiniLm.VERSION)
                                    .query(Boolean.class)
                                    .single();
            if (!model.enabled && mode == Mode.SEMANTIC)
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            if (!available && mode == Mode.HYBRID) mode = Mode.LEXICAL;
            if (available) {
                String vector;
                try {
                    String query = q.query.strip();
                    int end = Math.min(query.length(), Chunker.LENGTH);
                    if (Character.isHighSurrogate(query.charAt(end - 1))) end--;
                    vector = model.embed(List.of(query.substring(0, end))).getFirst();
                } catch (RuntimeException unavailable) {
                    if (mode == Mode.SEMANTIC)
                        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
                    mode = Mode.LEXICAL;
                    vector = null;
                }
                if (vector != null) {
                    String score =
                            "(1 - (c.embedding OPERATOR(public.<=>) cast(:vector as"
                                    + " public.vector)))";
                    ranks.add(
                            db.sql(
                                            SELECT
                                                    + score
                                                    + " score"
                                                    + filter
                                                    + " and "
                                                    + score
                                                    + " >= 0.25 order by score desc,c.id limit"
                                                    + " :limit")
                                    .params(params)
                                    .param("vector", vector)
                                    .param("model", MiniLm.VERSION)
                                    .query(Row.class)
                                    .list());
                }
            }
        }
        var hits =
                fuse(
                        ranks,
                        terms,
                        k,
                        q.budget == null ? 2400 : q.budget,
                        Boolean.TRUE.equals(q.rerank));
        return new Result(
                mode,
                (System.nanoTime() - start) / 1000000,
                hits.stream().mapToInt(h -> h.excerpt.length()).sum(),
                hits);
    }

    static List<Hit> fuse(
            List<List<Row>> ranks, List<String> terms, int k, int budget, boolean rerank) {
        Map<UUID, Double> scores = new HashMap<>();
        Map<UUID, Row> rows = new HashMap<>();
        for (var list : ranks) {
            int rank = 0;
            for (var row : list) {
                rows.put(row.chunkId, row);
                scores.merge(row.chunkId, 1d / (60 + (++rank)), Double::sum);
            }
        }
        if (rerank && !terms.isEmpty())
            rows.forEach(
                    (id, row) -> {
                        String text = (row.section + " " + row.excerpt).toLowerCase(Locale.ROOT);
                        scores.merge(
                                id,
                                0.01 * terms.stream().filter(text::contains).count() / terms.size(),
                                Double::sum);
                    });
        var selected = new ArrayList<Hit>();
        var seen = new HashSet<String>();
        for (var row :
                rows.values().stream()
                        .sorted(
                                Comparator.<Row>comparingDouble(r -> scores.get(r.chunkId))
                                        .reversed()
                                        .thenComparing(Row::chunkId))
                        .toList()) {
            if (selected.size() == k) break;
            if (row.excerpt.length() > budget || !seen.add(row.hash)) continue;
            budget -= row.excerpt.length();
            selected.add(row.hit(selected.size() + 1, scores.get(row.chunkId)));
        }
        return List.copyOf(selected);
    }
}
