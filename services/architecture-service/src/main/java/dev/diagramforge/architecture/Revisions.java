package dev.diagramforge.architecture;

import static org.springframework.http.HttpStatus.*;

import dev.diagramforge.architecture.GraphHistory.Side;
import dev.diagramforge.architecture.GraphStore.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.*;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/architectures/{id}")
class Revisions {
    private final GraphStore store;
    private final GraphHistory history;
    private final JdbcClient db;
    private final ObjectMapper json;

    Revisions(GraphStore store, GraphHistory history, JdbcClient db, ObjectMapper json) {
        this.store = store;
        this.history = history;
        this.db = db;
        this.json = json;
    }

    @ModelAttribute(binding = false)
    Scope scope(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID project) {
        return new Scope(project, UUID.fromString(jwt.getSubject()));
    }

    record Entry(
            UUID id,
            UUID parentId,
            UUID mergeParentId,
            UUID restoredFromId,
            UUID authorId,
            String author,
            Instant createdAt,
            String branchName,
            String label,
            String notes,
            String message,
            String name) {}

    @GetMapping("/timeline")
    List<Entry> timeline(
            @ModelAttribute Scope scope,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int offset) {
        store.read(scope, id);
        if (offset < 0) throw new ResponseStatusException(BAD_REQUEST);
        return db.sql(
                        """
select v.id,v.parent_id,v.merge_parent_id,v.restored_from_id,v.author_id,u.email author,
       v.created_at,v.branch_name,v.label,v.notes,v.message,v.name
from architecture.versions v join architecture.users u on u.id=v.author_id
where v.architecture_id=? order by v.created_at desc,v.id limit 100 offset ?
""")
                .params(id, offset)
                .query(Entry.class)
                .list();
    }

    @GetMapping("/branches")
    List<ArchitectureBranch> branches(@ModelAttribute Scope scope, @PathVariable UUID id) {
        store.read(scope, id);
        return db.sql(
                        "select name,revision,head_id from architecture.branches where"
                                + " architecture_id=? order by name")
                .param(id)
                .query(ArchitectureBranch.class)
                .list();
    }

    @GetMapping("/branches/{branch}")
    Architecture branch(
            @ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable String branch) {
        return store.read(scope, id, branch);
    }

    record Fork(
            @NotNull @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{0,79}") String name,
            @NotNull UUID versionId) {}

    @PostMapping("/branches")
    @Transactional
    @ResponseStatus(CREATED)
    public Architecture fork(
            @ModelAttribute Scope scope, @PathVariable UUID id, @Valid @RequestBody Fork fork) {
        store.lock(scope, id, false);
        store.history(scope, id, fork.versionId);
        if (db.sql(
                                "insert into"
                                    + " architecture.branches(architecture_id,name,revision,head_id)"
                                    + " values(?,?,0,?) on conflict do nothing")
                        .params(id, fork.name, fork.versionId)
                        .update()
                != 1) throw new ResponseStatusException(CONFLICT);
        return store.read(scope, id, fork.name);
    }

    record Save(@Valid @NotNull Commit commit, ArchitectureGraph graph) {}

    @PostMapping("/commits")
    Architecture save(
            @ModelAttribute Scope scope, @PathVariable UUID id, @Valid @RequestBody Save save) {
        return store.commit(
                scope,
                id,
                save.commit,
                null,
                null,
                g -> save.graph == null ? g : save.graph,
                null,
                null);
    }

    record Restore(@Valid @NotNull Commit commit, @NotNull UUID versionId) {}

    @PostMapping("/restore")
    Architecture restore(
            @ModelAttribute Scope scope,
            @PathVariable UUID id,
            @Valid @RequestBody Restore restore) {
        var previous = store.history(scope, id, restore.versionId);
        return store.commit(
                scope,
                id,
                restore.commit,
                previous.name(),
                previous.description(),
                g -> previous.graph(),
                null,
                previous.id());
    }

    @GetMapping("/compare")
    GraphHistory.Diff compare(
            @ModelAttribute Scope scope,
            @PathVariable UUID id,
            @RequestParam UUID from,
            @RequestParam UUID to) {
        return history.compare(store.history(scope, id, from), store.history(scope, id, to));
    }

    record Merge(
            @Valid @NotNull Commit commit,
            @NotBlank @Size(max = 80) String source,
            @NotNull UUID targetHead,
            @NotNull UUID sourceHead,
            @NotNull Map<@NotBlank @Size(max = 256) String, @NotNull Side> resolutions) {}

    record Preview(UUID baseId, GraphHistory.Merge candidate, GraphValidator.Report validation) {}

    @PostMapping("/merge/preview")
    Preview preview(
            @ModelAttribute Scope scope, @PathVariable UUID id, @Valid @RequestBody Merge input) {
        var target = store.read(scope, id, input.commit.branch());
        var source = store.read(scope, id, input.source);
        if (!target.version().id().equals(input.targetHead)
                || !source.version().id().equals(input.sourceHead)
                || target.branch().revision() != input.commit.revision())
            throw new ResponseStatusException(CONFLICT);
        var lineage =
                db.sql(
                                "select id,parent_id,merge_parent_id from architecture.versions"
                                        + " where architecture_id=?")
                        .param(id)
                        .query(GraphHistory.Parents.class)
                        .list();
        UUID base = GraphHistory.ancestor(lineage, input.targetHead, input.sourceHead);
        if (base.equals(input.sourceHead)) throw GraphErrors.invalid("ALREADY_MERGED");
        var result =
                history.merge(
                        store.history(scope, id, base),
                        target.version(),
                        source.version(),
                        input.resolutions);
        return new Preview(base, result, store.validate(scope, result.graph()));
    }

    @PostMapping("/merge")
    @Transactional
    public Architecture merge(
            @ModelAttribute Scope scope, @PathVariable UUID id, @Valid @RequestBody Merge input) {
        store.lock(scope, id, false);
        db.sql(
                        "select name from architecture.branches where architecture_id=? and name in"
                                + " (?,?) order by name for update")
                .params(id, input.source, input.commit.branch())
                .query(String.class)
                .list();
        var result = preview(scope, id, input).candidate;
        if (result.conflicts().size() != input.resolutions.size())
            throw GraphErrors.invalid("RESOLVE_MERGE_CONFLICTS");
        return store.commit(
                scope,
                id,
                input.commit,
                result.name(),
                result.description(),
                g -> result.graph(),
                input.sourceHead,
                null);
    }

    @GetMapping("/decisions")
    List<ArchitectureDecision> decisions(
            @ModelAttribute Scope scope,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "main") String branch,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(required = false) ArchitectureDecision.Status status) {
        if (q.length() > 200) throw new ResponseStatusException(BAD_REQUEST);
        return store.read(scope, id, branch).version().graph().decisions().stream()
                .filter(d -> status == null || d.status() == status)
                .filter(
                        d ->
                                (d.title() + " " + d.text())
                                        .toLowerCase(Locale.ROOT)
                                        .contains(q.strip().toLowerCase(Locale.ROOT)))
                .toList();
    }

    record Revision(
            UUID versionId,
            String branchName,
            UUID authorId,
            Instant createdAt,
            String message,
            ArchitectureDecision decision) {}

    @GetMapping("/decisions/{decisionId}/history")
    List<Revision> revisions(
            @ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID decisionId) {
        store.read(scope, id);
        // Include removals and restorations. A null decision is an explicit removal in this
        // version.
        return db.sql(
                        """
with entries as (select id,parent_id,branch_name,author_id,created_at,message,
    (select d from jsonb_array_elements(graph->'decisions') d where d->>'id'=?) adr
    from architecture.versions where architecture_id=?)
select e.* from entries e left join entries p on p.id=e.parent_id
where e.adr is distinct from p.adr order by e.created_at desc,e.id
""")
                .params(decisionId.toString(), id)
                .query(
                        (r, i) ->
                                new Revision(
                                        r.getObject("id", UUID.class),
                                        r.getString("branch_name"),
                                        r.getObject("author_id", UUID.class),
                                        r.getTimestamp("created_at").toInstant(),
                                        r.getString("message"),
                                        r.getString("adr") == null
                                                ? null
                                                : json.readValue(
                                                        r.getString("adr"),
                                                        ArchitectureDecision.class)))
                .list();
    }

    record RecordDecision(
            @NotNull @Valid Commit commit,
            @NotNull @Valid ArchitectureDecision decision,
            boolean create) {}

    @PostMapping("/decisions")
    Architecture record(
            @ModelAttribute Scope scope,
            @PathVariable UUID id,
            @Valid @RequestBody RecordDecision input) {
        return store.commit(scope, id, input.commit, null, null, g -> revise(g, input), null, null);
    }

    static ArchitectureGraph revise(ArchitectureGraph graph, RecordDecision input) {
        var d = input.decision;
        var decisions = new LinkedHashMap<UUID, ArchitectureDecision>();
        for (var entry : graph.decisions()) decisions.put(entry.id(), entry);
        var prior = decisions.get(d.id());
        if ((prior == null) != input.create) throw new ResponseStatusException(CONFLICT);
        if (d.status() == ArchitectureDecision.Status.SUPERSEDED
                || prior != null
                        && (prior.status() == ArchitectureDecision.Status.SUPERSEDED
                                || prior.status() == ArchitectureDecision.Status.REJECTED
                                || prior.status() == ArchitectureDecision.Status.ACCEPTED
                                        && d.status() != ArchitectureDecision.Status.ACCEPTED))
            throw GraphErrors.invalid("INVALID_DECISION_TRANSITION");
        if (prior != null
                && prior.supersedes() != null
                && !Objects.equals(d.supersedes(), prior.supersedes()))
            throw GraphErrors.invalid("IMMUTABLE_SUPERSESSION");
        if (d.supersedes() != null && (prior == null || prior.supersedes() == null))
            for (UUID replaced : d.supersedes()) {
                var old = decisions.get(replaced);
                if (d.id().equals(replaced)
                        || old == null
                        || old.status() != ArchitectureDecision.Status.ACCEPTED
                        || d.status() != ArchitectureDecision.Status.ACCEPTED)
                    throw GraphErrors.invalid("INVALID_SUPERSESSION");
                decisions.put(replaced, old.retire());
            }
        decisions.put(d.id(), d);
        return graph.withDecisions(List.copyOf(decisions.values()));
    }
}
