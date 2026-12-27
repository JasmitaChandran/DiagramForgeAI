package dev.diagramforge.architecture;

import static org.springframework.http.HttpStatus.*;

import dev.diagramforge.architecture.ConfigurationReader.Upload;
import dev.diagramforge.architecture.GraphStore.Scope;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/api/v1/projects/{project}/architectures/{architecture}")
class Exploration {
    private final GraphStore graphs;
    private final ConfigurationReader configurations;
    private final DriftDetector detector;
    private final RequestFlows flows;
    private final JdbcClient db;
    private final ObjectMapper json;

    Exploration(
            GraphStore graphs,
            ConfigurationReader configurations,
            DriftDetector detector,
            RequestFlows flows,
            JdbcClient db,
            ObjectMapper json) {
        this.graphs = graphs;
        this.configurations = configurations;
        this.detector = detector;
        this.flows = flows;
        this.db = db;
        this.json = json;
    }

    @ModelAttribute(binding = false)
    Scope scope(@PathVariable UUID project, @AuthenticationPrincipal Jwt user) {
        return new Scope(project, UUID.fromString(user.getSubject()));
    }

    record DriftInput(
            @NotNull UUID versionId,
            @NotEmpty @Size(max = 8) List<@Valid @NotNull Upload> files,
            @NotNull @Size(max = 100) Map<@NotNull UUID, @NotBlank @Size(max = 161) String> mapping,
            boolean completeInventory) {}

    @PostMapping("/drift")
    DriftDetector.Report drift(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody DriftInput input) {
        var version = graphs.history(scope, architecture, input.versionId());
        return detector.compare(
                version,
                configurations.read(input.files()),
                input.mapping(),
                input.completeInventory());
    }

    record Propose(
            @NotNull @Valid DriftInput input,
            @NotNull @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{0,79}") String branch,
            @NotNull @Min(0) Long revision,
            @NotEmpty @Size(max = 100) List<@NotNull UUID> selected) {}

    record Proposal(
            UUID id,
            UUID baseVersionId,
            String branch,
            long revision,
            String state,
            Instant createdAt) {}

    record Review(
            Proposal proposal,
            List<DriftDetector.Finding> findings,
            ArchitectureGraph before,
            ArchitectureGraph after) {}

    record Resolution(@NotNull Boolean accept) {}

    record Resolved(Review review, Architecture saved) {}

    @PostMapping("/drift/proposals")
    @ResponseStatus(CREATED)
    @Transactional
    public Review propose(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody Propose input) {
        graphs.lock(scope, architecture, false);
        var head = graphs.read(scope, architecture, input.branch());
        requireHead(head, input.input().versionId(), input.revision());
        var report =
                detector.compare(
                        head.version(),
                        configurations.read(input.input().files()),
                        input.input().mapping(),
                        input.input().completeInventory());
        var candidate = detector.propose(head.version().graph(), report, input.selected());
        var validation = graphs.validate(scope, candidate);
        if (!validation.valid()) throw new GraphErrors.Invalid(validation);
        var findings =
                report.findings().stream().filter(f -> input.selected().contains(f.id())).toList();
        UUID id = UUID.randomUUID();
        db.sql(
                        """
insert into architecture.drift_proposals(id,architecture_id,base_version_id,branch,revision,findings,candidate)
values(?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))
""")
                .params(
                        id,
                        architecture,
                        head.version().id(),
                        head.branch().name(),
                        head.branch().revision(),
                        json.writeValueAsString(findings),
                        json.writeValueAsString(candidate))
                .update();
        return review(scope, architecture, id, false);
    }

    @GetMapping("/drift/proposals")
    List<Proposal> proposals(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @RequestParam(defaultValue = "0") int offset) {
        if (offset < 0) throw new ResponseStatusException(BAD_REQUEST);
        graphs.read(scope, architecture);
        return db.sql(
                        """
select id,base_version_id,branch,revision,state,created_at from architecture.drift_proposals
where architecture_id=? order by created_at desc,id limit 100 offset ?
""")
                .params(architecture, offset)
                .query(Proposal.class)
                .list();
    }

    @GetMapping("/drift/proposals/{id}")
    Review proposal(
            @ModelAttribute Scope scope, @PathVariable UUID architecture, @PathVariable UUID id) {
        return review(scope, architecture, id, false);
    }

    @PostMapping("/drift/proposals/{id}/resolve")
    @Transactional
    public Resolved resolve(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @PathVariable UUID id,
            @Valid @RequestBody Resolution input) {
        graphs.lock(scope, architecture, false);
        var review = review(scope, architecture, id, true);
        if (!"OPEN".equals(review.proposal().state())) throw new ResponseStatusException(CONFLICT);
        var p = review.proposal();
        Architecture saved = null;
        if (input.accept()) {
            requireHead(
                    graphs.read(scope, architecture, p.branch()), p.baseVersionId(), p.revision());
            saved =
                    graphs.commit(
                            scope,
                            architecture,
                            new GraphStore.Commit(
                                    p.branch(),
                                    p.revision(),
                                    "Accept configuration drift proposal"),
                            null,
                            null,
                            g -> review.after(),
                            null,
                            null);
        }
        db.sql("update architecture.drift_proposals set state=? where id=? and architecture_id=?")
                .params(input.accept() ? "ACCEPTED" : "REJECTED", id, architecture)
                .update();
        return new Resolved(review(scope, architecture, id, false), saved);
    }

    private Review review(Scope scope, UUID architecture, UUID id, boolean lock) {
        graphs.read(scope, architecture);
        return db.sql(
                        """
                        select * from architecture.drift_proposals where architecture_id=? and id=?
                        """
                                + (lock ? " for update" : ""))
                .params(architecture, id)
                .query(
                        (row, number) -> {
                            var p =
                                    new Proposal(
                                            id,
                                            row.getObject("base_version_id", UUID.class),
                                            row.getString("branch"),
                                            row.getLong("revision"),
                                            row.getString("state"),
                                            row.getTimestamp("created_at").toInstant());
                            var findings =
                                    List.of(
                                            json.readValue(
                                                    row.getString("findings"),
                                                    DriftDetector.Finding[].class));
                            var candidate =
                                    json.readValue(
                                            row.getString("candidate"), ArchitectureGraph.class);
                            return new Review(
                                    p,
                                    findings,
                                    graphs.history(scope, architecture, p.baseVersionId()).graph(),
                                    candidate);
                        })
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private static void requireHead(Architecture head, UUID expected, long revision) {
        if (!head.version().id().equals(expected) || head.branch().revision() != revision)
            throw new ResponseStatusException(CONFLICT);
    }

    record PlaybackInput(
            @NotNull @Valid RequestFlows.Definition workflow,
            @Valid FailureSimulator.Scenario scenario) {}

    record Workflow(
            UUID id, long revision, Instant updatedAt, RequestFlows.Definition definition) {}

    record SaveWorkflow(
            @Min(0) Long revision, @NotNull @Valid RequestFlows.Definition definition) {}

    @PostMapping("/workflows/playback")
    RequestFlows.Playback playback(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody PlaybackInput input) {
        var version = graphs.history(scope, architecture, input.workflow().versionId());
        return flows.build(version, input.workflow(), input.scenario());
    }

    @GetMapping("/workflows")
    List<Workflow> workflows(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @RequestParam(defaultValue = "0") int offset) {
        if (offset < 0) throw new ResponseStatusException(BAD_REQUEST);
        graphs.read(scope, architecture);
        return db.sql(
                        """
                        select id,revision,updated_at,definition from architecture.request_workflows
                        where architecture_id=? order by updated_at desc,id limit 100 offset ?
                        """)
                .params(architecture, offset)
                .query(this::workflow)
                .list();
    }

    @PostMapping("/workflows")
    @ResponseStatus(CREATED)
    @Transactional
    public Workflow createWorkflow(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody SaveWorkflow input) {
        graphs.lock(scope, architecture, false);
        validateFlow(scope, architecture, input.definition());
        UUID id = UUID.randomUUID();
        return db.sql(
                        """
insert into architecture.request_workflows(id,architecture_id,version_id,definition)
values(?,?,?,cast(? as jsonb)) returning id,revision,updated_at,definition
""")
                .params(
                        id,
                        architecture,
                        input.definition().versionId(),
                        json.writeValueAsString(input.definition()))
                .query(this::workflow)
                .single();
    }

    @PutMapping("/workflows/{id}")
    @Transactional
    public Workflow updateWorkflow(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @PathVariable UUID id,
            @Valid @RequestBody SaveWorkflow input) {
        graphs.lock(scope, architecture, false);
        if (input.revision() == null) throw new ResponseStatusException(BAD_REQUEST);
        validateFlow(scope, architecture, input.definition());
        return db.sql(
                        """
update architecture.request_workflows set version_id=?, definition=cast(? as jsonb),revision=revision+1,updated_at=clock_timestamp()
where architecture_id=? and id=? and revision=? returning id,revision,updated_at,definition
""")
                .params(
                        input.definition().versionId(),
                        json.writeValueAsString(input.definition()),
                        architecture,
                        id,
                        input.revision())
                .query(this::workflow)
                .optional()
                .orElseThrow(() -> missingOrStale(architecture, id));
    }

    @DeleteMapping("/workflows/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteWorkflow(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @PathVariable UUID id,
            @RequestParam long revision) {
        graphs.lock(scope, architecture, false);
        if (db.sql(
                                "delete from architecture.request_workflows where architecture_id=?"
                                        + " and id=? and revision=?")
                        .params(architecture, id, revision)
                        .update()
                != 1) throw missingOrStale(architecture, id);
    }

    private ResponseStatusException missingOrStale(UUID architecture, UUID id) {
        return new ResponseStatusException(
                db.sql(
                                        "select id from architecture.request_workflows where"
                                                + " architecture_id=? and id=?")
                                .params(architecture, id)
                                .query(UUID.class)
                                .optional()
                                .isPresent()
                        ? CONFLICT
                        : NOT_FOUND);
    }

    private void validateFlow(Scope scope, UUID architecture, RequestFlows.Definition definition) {
        flows.build(graphs.history(scope, architecture, definition.versionId()), definition, null);
    }

    private Workflow workflow(java.sql.ResultSet row, int number) throws java.sql.SQLException {
        return new Workflow(
                row.getObject("id", UUID.class),
                row.getLong("revision"),
                row.getTimestamp("updated_at").toInstant(),
                json.readValue(row.getString("definition"), RequestFlows.Definition.class));
    }
}
