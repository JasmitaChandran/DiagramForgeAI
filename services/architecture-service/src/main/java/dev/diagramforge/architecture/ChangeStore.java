package dev.diagramforge.architecture;

import static org.springframework.http.HttpStatus.*;

import dev.diagramforge.architecture.GraphStore.Scope;

import jakarta.validation.Validator;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Service
@Profile("platform")
class ChangeStore {
    private final JdbcClient db;
    private final ObjectMapper json;
    private final GraphStore graphs;
    private final PatchCompiler compiler;
    private final GraphPatch.Engine engine;
    private final ImpactAnalyzer analyzer;
    private final Validator validator;

    ChangeStore(
            JdbcClient db,
            ObjectMapper json,
            GraphStore graphs,
            PatchCompiler compiler,
            GraphPatch.Engine engine,
            ImpactAnalyzer analyzer,
            Validator validator) {
        this.db = db;
        this.json = json;
        this.graphs = graphs;
        this.compiler = compiler;
        this.engine = engine;
        this.analyzer = analyzer;
        this.validator = validator;
    }

    record Review(
            GraphPatch proposal,
            ArchitectureGraph before,
            ArchitectureGraph after,
            List<UUID> selected,
            ImpactAnalyzer.Report impact,
            List<ArchitectureIssue> issues,
            List<DecisionConflicts.Conflict> decisionConflicts) {}

    record Stored(GraphPatch patch, String state) {}

    @Transactional
    public Review open(Scope scope, UUID architecture, UUID job, GraphPatch.Plan input) {
        var head = graphs.read(scope, architecture);
        if (input == null || !validator.validate(input).isEmpty())
            throw GraphPatch.invalid("INVALID_CHANGE_PLAN");
        requireHead(head, input);
        var prior = lookup(scope, architecture, job, false);
        if (prior.isEmpty()) {
            var patch = compiler.compile(job, input, head.version().graph());
            db.sql(
                            """
insert into architecture.change_proposals(id,architecture_id,base_version_id,owner_id,patch)
values(?,?,?,?,cast(? as jsonb)) on conflict(id) do nothing
""")
                    .params(
                            job,
                            architecture,
                            input.baseVersionId(),
                            scope.owner(),
                            json.writeValueAsString(patch))
                    .update();
        }
        var proposal = active(scope, architecture, job, false);
        return review(
                scope,
                head,
                proposal,
                proposal.operations().stream().map(GraphPatch.Operation::id).toList());
    }

    Review preview(Scope scope, UUID architecture, UUID id, List<UUID> selected) {
        var head = graphs.read(scope, architecture);
        return review(scope, head, active(scope, architecture, id, false), selected);
    }

    private Review review(Scope scope, Architecture head, GraphPatch patch, List<UUID> ids) {
        requireHead(head, patch.plan());
        var before = head.version().graph();
        var conflicts = DecisionConflicts.find(before, patch.plan());
        requireCompleteReplacement(conflicts, patch, ids);
        var after = engine.apply(before, patch, ids);
        return new Review(
                patch,
                before,
                after,
                ids,
                analyzer.analyze(before, after),
                graphs.validate(scope, after).issues(),
                conflicts);
    }

    private static void requireCompleteReplacement(
            List<DecisionConflicts.Conflict> conflicts, GraphPatch patch, List<UUID> ids) {
        if (!conflicts.isEmpty() && ids.size() != patch.operations().size())
            throw GraphPatch.invalid("REVISED_DECISION_REQUIRES_ALL_CHANGES");
    }

    private void requireHead(Architecture head, GraphPatch.Plan plan) {
        if (!head.id().equals(plan.architectureId())) throw new ResponseStatusException(NOT_FOUND);
        if (!head.branch().headId().equals(plan.baseVersionId())
                || head.branch().revision() != plan.baseRevision())
            throw new ResponseStatusException(CONFLICT);
    }

    @Transactional
    public Architecture accept(Scope scope, UUID architecture, UUID id, List<UUID> selected) {
        return accept(scope, architecture, id, selected, List.of());
    }

    @Transactional
    public Architecture accept(
            Scope scope, UUID architecture, UUID id, List<UUID> selected, List<UUID> acknowledged) {
        var patch = active(scope, architecture, id, true);
        var plan = patch.plan();
        var head = graphs.read(scope, architecture);
        requireHead(head, plan);
        var conflicts = DecisionConflicts.find(head.version().graph(), plan);
        requireCompleteReplacement(conflicts, patch, selected);
        var required =
                conflicts.stream()
                        .map(DecisionConflicts.Conflict::decisionId)
                        .collect(java.util.stream.Collectors.toSet());
        if (!required.equals(acknowledged == null ? Set.of() : new HashSet<>(acknowledged)))
            throw GraphPatch.invalid("ACKNOWLEDGE_DECISION_CONFLICTS");
        if (!plan.warnings().isEmpty()) throw GraphPatch.invalid("RESOLVE_REQUIREMENT_CONFLICTS");
        var result =
                graphs.commit(
                        scope,
                        architecture,
                        new GraphStore.Commit(
                                "main",
                                plan.baseRevision(),
                                "Approve proposal · "
                                        + plan.requestedChange()
                                                .substring(
                                                        0,
                                                        Math.min(
                                                                450,
                                                                plan.requestedChange().length()))),
                        null,
                        null,
                        g -> {
                            var graph = engine.apply(g, patch, selected);
                            if (!required.isEmpty()
                                    && graph.decisions().stream()
                                            .noneMatch(
                                                    d ->
                                                            d.status()
                                                                            == ArchitectureDecision
                                                                                    .Status.ACCEPTED
                                                                    && d.supersedes() != null
                                                                    && new HashSet<>(d.supersedes())
                                                                            .equals(required)))
                                throw GraphPatch.invalid("REVISED_DECISION_REQUIRED");
                            return graph;
                        },
                        null,
                        null);
        db.sql(
                        """
update architecture.change_proposals set state='ACCEPTED',resolved_at=clock_timestamp(),
selected=cast(? as uuid[]), applied_version_id=? where id=?
""")
                .params(
                        "{"
                                + String.join(",", selected.stream().map(UUID::toString).toList())
                                + "}",
                        result.version().id(),
                        id)
                .update();
        return result;
    }

    @Transactional
    public void reject(Scope scope, UUID architecture, UUID id) {
        graphs.read(scope, architecture);
        active(scope, architecture, id, true);
        db.sql(
                        "update architecture.change_proposals set"
                                + " state='REJECTED',resolved_at=clock_timestamp() where id=?")
                .param(id)
                .update();
    }

    private GraphPatch active(Scope scope, UUID architecture, UUID id, boolean lock) {
        var stored =
                lookup(scope, architecture, id, lock)
                        .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (!stored.state.equals("OPEN")) throw new ResponseStatusException(CONFLICT);
        return stored.patch;
    }

    private Optional<Stored> lookup(Scope scope, UUID architecture, UUID id, boolean lock) {
        return db.sql(
                        """
select c.patch,c.state from architecture.change_proposals c
join architecture.architectures a on a.id=c.architecture_id
join architecture.projects p on p.id=a.project_id
where c.id=? and c.architecture_id=? and p.id=? and p.owner_id=? and c.owner_id=p.owner_id
and a.deleted_at is null and p.deleted_at is null
"""
                                + (lock ? " for update of c" : ""))
                .params(id, architecture, scope.project(), scope.owner())
                .query(
                        (rs, n) ->
                                new Stored(
                                        json.readValue(rs.getString(1), GraphPatch.class),
                                        rs.getString(2)))
                .optional();
    }
}
