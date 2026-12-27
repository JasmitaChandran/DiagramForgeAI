package dev.diagramforge.architecture;

import static org.springframework.http.HttpStatus.*;

import dev.diagramforge.platform.Event;
import dev.diagramforge.platform.Outbox;
import dev.diagramforge.platform.RequestContext;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.function.UnaryOperator;

@Service
@Profile("platform")
class GraphStore {
    record Scope(UUID project, UUID owner) {}

    record Summary(UUID id, String name, String description, long revision, UUID headId) {}

    private final JdbcClient db;
    private final ObjectMapper json;
    private final GraphValidator validator;
    private final Outbox outbox;

    GraphStore(JdbcClient db, ObjectMapper json, GraphValidator validator, Outbox outbox) {
        this.db = db;
        this.json = json;
        this.validator = validator;
        this.outbox = outbox;
    }

    private static final String OWNED =
            """
            from architecture.architectures a
            join architecture.projects p on p.id=a.project_id
            join architecture.branches b on b.architecture_id=a.id and b.name=?
            join architecture.versions v on v.id=b.head_id
            where p.id=? and p.owner_id=? and p.deleted_at is null and a.deleted_at is null
            """;

    // Hold a shared lock only on writes to serialize project deletion with a commit.
    private void requireProject(Scope scope, boolean writing) {
        db.sql(
                        "select id from architecture.projects where id=? and owner_id=? and"
                                + " deleted_at is null"
                                + (writing ? " for share" : ""))
                .params(scope.project(), scope.owner())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    GraphValidator.Report validate(Scope scope, ArchitectureGraph graph) {
        requireProject(scope, false);
        return validator.inspect(graph);
    }

    List<Summary> search(Scope scope, String query, int offset) {
        if (query.length() > 120 || offset < 0) throw new ResponseStatusException(BAD_REQUEST);
        requireProject(scope, false);
        return db.sql(
                        "select a.id,v.name,v.description,b.revision,b.head_id "
                                + OWNED
                                + """
and (strpos(lower(v.name || ' ' || v.description),lower(?)) > 0
     or exists (select 1 from jsonb_array_elements(v.graph->'nodes') n
         where strpos(lower(concat_ws(' ', n->>'displayName', n->>'technology',
                                       n->>'componentType')),lower(?)) > 0))
order by v.created_at desc,a.id limit 100 offset ?
""")
                .params(
                        "main",
                        scope.project(),
                        scope.owner(),
                        query.strip(),
                        query.strip(),
                        offset)
                .query(Summary.class)
                .list();
    }

    Architecture read(Scope scope, UUID id) {
        return read(scope, id, "main");
    }

    Architecture read(Scope scope, UUID id, String branchName) {
        return db.sql("select b.revision,v.* " + OWNED + " and a.id=?")
                .params(branchName, scope.project(), scope.owner(), id)
                .query(
                        (rs, i) -> {
                            var version = version(rs);
                            var branch =
                                    new ArchitectureBranch(
                                            branchName, rs.getLong("revision"), version.id());
                            return new Architecture(
                                    id,
                                    scope.project(),
                                    branch,
                                    version,
                                    validator.inspect(version.graph()).issues());
                        })
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    ArchitectureVersion history(Scope scope, UUID id, UUID version) {
        return db.sql(
                        """
select v.* from architecture.versions v
join architecture.architectures a on a.id=v.architecture_id
join architecture.projects p on p.id=a.project_id
where p.id=? and p.owner_id=? and p.deleted_at is null and a.deleted_at is null and a.id=? and v.id=?
""")
                .params(scope.project(), scope.owner(), id, version)
                .query((rs, i) -> version(rs))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private ArchitectureVersion version(ResultSet rs) throws SQLException {
        return new ArchitectureVersion(
                rs.getObject("id", UUID.class),
                rs.getObject("parent_id", UUID.class),
                rs.getObject("author_id", UUID.class),
                rs.getTimestamp("created_at").toInstant(),
                rs.getString("name"),
                rs.getString("description"),
                json.readValue(rs.getString("graph"), ArchitectureGraph.class),
                rs.getString("branch_name"),
                rs.getString("label"),
                rs.getString("notes"),
                rs.getString("message"),
                rs.getObject("merge_parent_id", UUID.class),
                rs.getObject("restored_from_id", UUID.class));
    }

    @Transactional
    public Architecture create(
            Scope scope, String name, String description, ArchitectureGraph graph) {
        requireProject(scope, true);
        UUID id = UUID.randomUUID();
        db.sql("insert into architecture.architectures(id,project_id) values(?,?)")
                .params(id, scope.project())
                .update();
        var version =
                append(
                        scope,
                        id,
                        null,
                        name,
                        description,
                        graph,
                        new Commit("main", 0, "Initial architecture"),
                        null,
                        null);
        publishDecisions(scope, id, version, 0, ArchitectureGraph.empty(), graph);
        db.sql(
                        "insert into architecture.branches(architecture_id,name,revision,head_id)"
                                + " values(?,'main',0,?)")
                .params(id, version)
                .update();
        return read(scope, id);
    }

    @Transactional
    public Architecture update(
            Scope scope,
            UUID id,
            long revision,
            String name,
            String description,
            UnaryOperator<ArchitectureGraph> edit) {
        return commit(
                scope,
                id,
                new Commit(
                        "main",
                        revision,
                        name == null ? "Update graph" : "Edit architecture details"),
                name,
                description,
                edit,
                null,
                null);
    }

    record Commit(
            @jakarta.validation.constraints.NotNull
                    @jakarta.validation.constraints.Pattern(
                            regexp = "[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
                    String branch,
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Min(0)
                    Long revision,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 500)
                    String message,
            @jakarta.validation.constraints.Size(max = 120) String label,
            @jakarta.validation.constraints.Size(max = 2000) String notes) {
        Commit(String branch, long revision, String message) {
            this(branch, revision, message, "", "");
        }
    }

    void lock(Scope scope, UUID id, boolean deleting) {
        requireProject(scope, true);
        db.sql(
                        "select id from architecture.architectures where id=? and project_id=? and"
                                + " deleted_at is null "
                                + (deleting ? "for update" : "for share"))
                .params(id, scope.project())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Transactional
    public Architecture commit(
            Scope scope,
            UUID id,
            Commit commit,
            String name,
            String description,
            UnaryOperator<ArchitectureGraph> edit,
            UUID mergeParent,
            UUID restoredFrom) {
        lock(scope, id, false);
        var previous = check(scope, id, commit.branch(), commit.revision());
        var graph = edit.apply(previous.graph());
        var next =
                append(
                        scope,
                        id,
                        previous.id(),
                        name == null ? previous.name() : name,
                        description == null ? previous.description() : description,
                        graph,
                        commit,
                        mergeParent,
                        restoredFrom);
        int changed =
                db.sql(
                                """
                                update architecture.branches set revision=revision+1,head_id=?
                                where architecture_id=? and name=? and revision=?
                                """)
                        .params(next, id, commit.branch(), commit.revision())
                        .update();
        if (changed != 1) throw new ResponseStatusException(CONFLICT);
        if ("main".equals(commit.branch()))
            publishDecisions(scope, id, next, commit.revision() + 1, previous.graph(), graph);
        return read(scope, id, commit.branch());
    }

    @Transactional
    public void delete(Scope scope, UUID id, long revision) {
        lock(scope, id, true);
        var previous = check(scope, id, "main", revision);
        publishDecisions(
                scope,
                id,
                previous.id(),
                revision + 1,
                previous.graph(),
                ArchitectureGraph.empty());
        db.sql("update architecture.architectures set deleted_at=now() where id=? and project_id=?")
                .params(id, scope.project())
                .update();
    }

    private ArchitectureVersion check(Scope scope, UUID id, String branch, long revision) {
        if (revision < 0) throw new ResponseStatusException(BAD_REQUEST);
        var current = read(scope, id, branch);
        if (current.branch().revision() != revision) throw new ResponseStatusException(CONFLICT);
        return current.version();
    }

    private void publishDecisions(
            Scope scope,
            UUID architecture,
            UUID version,
            long revision,
            ArchitectureGraph before,
            ArchitectureGraph after) {
        var old = accepted(before);
        var current = accepted(after);
        var ids = new LinkedHashSet<>(old.keySet());
        ids.addAll(current.keySet());
        for (UUID id : ids) {
            var d = current.get(id);
            if (Objects.equals(old.get(id), d)) continue;
            outbox.append(
                    Event.Type.ArchitectureDecisionChanged,
                    scope.project(),
                    RequestContext.id(),
                    Map.of(
                            "architectureId",
                            architecture,
                            "decisionId",
                            id,
                            "ownerId",
                            scope.owner(),
                            "versionId",
                            version,
                            "revision",
                            revision,
                            "active",
                            d != null,
                            "title",
                            d == null ? "" : d.title(),
                            "text",
                            d == null ? "" : d.text()));
        }
    }

    private static Map<UUID, ArchitectureDecision> accepted(ArchitectureGraph graph) {
        var result = new LinkedHashMap<UUID, ArchitectureDecision>();
        for (var d : graph.decisions())
            if (d.status() == ArchitectureDecision.Status.ACCEPTED) result.put(d.id(), d);
        return result;
    }

    private UUID append(
            Scope scope,
            UUID id,
            UUID parent,
            String name,
            String description,
            ArchitectureGraph graph,
            Commit commit,
            UUID mergeParent,
            UUID restoredFrom) {
        var report = validator.inspect(graph);
        if (!report.valid()) throw new GraphErrors.Invalid(report);
        UUID version = UUID.randomUUID();
        db.sql(
                        "insert into architecture.snapshots(id,project_id,graph) values(?,?,cast(?"
                                + " as jsonb))")
                .params(version, scope.project(), json.writeValueAsString(graph.projection()))
                .update();
        db.sql(
                        """
insert into architecture.versions(id,architecture_id,parent_id,author_id,name,description,graph,
    branch_name,label,notes,message,merge_parent_id,restored_from_id)
values(?,?,?,?,?,?,cast(? as jsonb),?,?,?,?,?,?)
""")
                .param(version)
                .param(id)
                .param(parent)
                .param(scope.owner())
                .param(name.strip())
                .param(description == null ? "" : description)
                .param(json.writeValueAsString(graph))
                .param(commit.branch())
                .param(Objects.requireNonNullElse(commit.label(), ""))
                .param(Objects.requireNonNullElse(commit.notes(), ""))
                .param(commit.message().strip())
                .param(mergeParent)
                .param(restoredFrom)
                .update();
        outbox.append(
                Event.Type.ArchitectureVersionCreated,
                scope.project(),
                RequestContext.id(),
                Map.of("versionId", version));
        return version;
    }
}
