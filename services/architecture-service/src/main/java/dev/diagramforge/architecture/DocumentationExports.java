package dev.diagramforge.architecture;

import dev.diagramforge.architecture.GraphStore.Scope;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/architectures/{architecture}/documentation/exports")
class DocumentationExports {
    private final GraphStore graphs;
    private final JdbcClient db;

    DocumentationExports(GraphStore graphs, JdbcClient db) {
        this.graphs = graphs;
        this.db = db;
    }

    enum Format {
        JSON,
        MERMAID,
        PLANTUML,
        SVG,
        PNG,
        MARKDOWN,
        HTML,
        PDF
    }

    enum Action {
        DOWNLOAD,
        COPY,
        PRINT
    }

    record Input(@NotNull UUID versionId, @NotNull Format format, @NotNull Action action) {}

    record Entry(UUID id, UUID versionId, Format format, Action action, Instant createdAt) {}

    @ModelAttribute(binding = false)
    Scope scope(@PathVariable UUID project, @AuthenticationPrincipal Jwt jwt) {
        return new Scope(project, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping
    List<Entry> entries(@ModelAttribute Scope scope, @PathVariable UUID architecture) {
        graphs.read(scope, architecture);
        return db.sql(
                        """
select id,version_id,format,action,created_at from architecture.documentation_exports
where architecture_id=? order by created_at desc,id limit 100
""")
                .param(architecture)
                .query(Entry.class)
                .list();
    }

    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    @Transactional
    public Entry record(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @Valid @RequestBody Input input) {
        graphs.lock(scope, architecture, false);
        graphs.history(scope, architecture, input.versionId());
        if ((input.action() == Action.PRINT) != (input.format() == Format.PDF))
            throw GraphErrors.invalid("INVALID_EXPORT_ACTION");
        return db.sql(
                        """
insert into architecture.documentation_exports(architecture_id,version_id,format,action) values (?,?,?,?)
returning id,version_id,format,action,created_at
""")
                .params(
                        architecture,
                        input.versionId(),
                        input.format().name(),
                        input.action().name())
                .query(Entry.class)
                .single();
    }
}
