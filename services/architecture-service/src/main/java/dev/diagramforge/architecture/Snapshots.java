package dev.diagramforge.architecture;

import dev.diagramforge.platform.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/versions")
class Snapshots implements EventHandler {
    private final JdbcClient db;
    private final ObjectMapper json;
    private final Outbox outbox;

    Snapshots(JdbcClient db, ObjectMapper json, Outbox outbox) {
        this.db = db;
        this.json = json;
        this.outbox = outbox;
    }

    record Edge(@NotBlank String from, @NotBlank String to) {}
    record Graph(@NotEmpty @Size(max = 100) List<@NotBlank @Pattern(regexp = "[A-Za-z0-9_.-]{1,64}") String> nodes,
                 @NotNull @Size(max = 300) List<@NotNull @Valid Edge> edges) {}
    record Version(UUID versionId, UUID projectId, Graph graph) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Version snapshot(@PathVariable UUID project, @AuthenticationPrincipal Jwt user, @Valid @RequestBody Graph graph) {
        var ids = new HashSet<>(graph.nodes());
        if (ids.size() != graph.nodes().size() || graph.edges().stream()
                .anyMatch(edge -> !ids.contains(edge.from()) || !ids.contains(edge.to()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var version = UUID.randomUUID();
        int created = db.sql("""
                insert into architecture.snapshots(id,project_id,graph)
                select ?,id,cast(? as jsonb) from architecture.projects where id=? and owner_id=? and deleted_at is null for share
                """).params(version, json.writeValueAsString(graph), project, UUID.fromString(user.getSubject())).update();
        if (created != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        outbox.append(Event.Type.ArchitectureVersionCreated, project, RequestContext.id(), Map.of("versionId", version));
        return new Version(version, project, graph);
    }

    private Optional<Graph> find(UUID project, UUID version, UUID owner) {
        return db.sql("""
                select s.graph::text from architecture.snapshots s
                join architecture.projects p on p.id=s.project_id
                left join architecture.versions v on v.id=s.id
                left join architecture.architectures a on a.id=v.architecture_id
                where s.id=? and s.project_id=? and p.owner_id=? and p.deleted_at is null and a.deleted_at is null
                """).params(version, project, owner).query(String.class).optional()
                .map(raw -> json.readValue(raw, Graph.class));
    }

    @GetMapping("/{id}")
    Version version(@PathVariable UUID project, @PathVariable UUID id, @AuthenticationPrincipal Jwt user) {
        return new Version(id, project, find(project, id, UUID.fromString(user.getSubject()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }

    @Override
    public void receive(Event event) {
        // The inbox itself records document lifecycle notifications without copying document contents.
        if (event.eventType() != Event.Type.ArchitectureAnalysisRequested) return;
        var job = event.id("jobId");
        var graph = find(event.projectId(), event.id("versionId"), event.id("ownerId"));
        if (graph.isEmpty() || graph.get().nodes().isEmpty()) {
            outbox.append(Event.Type.ArchitectureAnalysisFailed, event.projectId(), event.correlationId(),
                    Map.of("jobId", job, "code", graph.isEmpty() ? "VERSION_UNAVAILABLE" : "EMPTY_GRAPH"));
            return;
        }
        var snapshot = graph.get();
        var isolated = new LinkedHashSet<>(snapshot.nodes());
        for (var edge : snapshot.edges()) {
            isolated.remove(edge.from());
            isolated.remove(edge.to());
        }
        var report = Map.of("nodes", snapshot.nodes().size(), "edges", snapshot.edges().size(), "isolated", isolated);
        outbox.append(Event.Type.ArchitectureAnalysisCompleted, event.projectId(), event.correlationId(),
                Map.of("jobId", job, "result", report));
    }
}
