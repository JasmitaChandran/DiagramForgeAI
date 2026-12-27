package dev.diagramforge.architecture;

import dev.diagramforge.architecture.GraphStore.Scope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.function.UnaryOperator;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/architectures")
class Architectures {
    private final GraphStore store;

    Architectures(GraphStore store) { this.store = store; }

    // Never bind identity or ownership from body, path extensions or query parameters.
    @ModelAttribute(binding = false)
    Scope scope(@AuthenticationPrincipal Jwt user, @PathVariable UUID project) {
        return new Scope(project, UUID.fromString(user.getSubject()));
    }

    record Metadata(@NotBlank @Size(max = 120) String name, @Size(max = 2000) String description) {}
    record Document(@NotNull @Min(1) @Max(1) Integer schemaVersion, @NotBlank @Size(max = 120) String name,
                    @NotNull @Size(max = 2000) String description, @NotNull ArchitectureGraph graph,
                    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) UUID versionId) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Architecture create(@ModelAttribute Scope scope, @Valid @RequestBody Metadata input) {
        return store.create(scope, input.name(), input.description(), ArchitectureGraph.empty());
    }

    @GetMapping
    List<GraphStore.Summary> list(@ModelAttribute Scope scope, @RequestParam(defaultValue = "") String q,
                                  @RequestParam(defaultValue = "0") int offset) {
        return store.search(scope, q, offset);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    Architecture load(@ModelAttribute Scope scope, @Valid @RequestBody Document input) {
        return store.create(scope, input.name(), input.description(), input.graph());
    }

    @PostMapping("/validate")
    GraphValidator.Report validate(@ModelAttribute Scope scope, @RequestBody ArchitectureGraph graph) {
        return store.validate(scope, graph);
    }

    @GetMapping("/{id}")
    Architecture read(@ModelAttribute Scope scope, @PathVariable UUID id) {
        return store.read(scope, id);
    }

    @GetMapping("/{id}/versions/{version}")
    ArchitectureVersion version(@ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID version) {
        return store.history(scope, id, version);
    }

    @GetMapping("/{id}/export")
    Document export(@ModelAttribute Scope scope, @PathVariable UUID id) {
        var version = store.read(scope, id).version();
        return new Document(1, version.name(), version.description(), version.graph(), null);
    }

    @PutMapping("/{id}")
    Architecture rename(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                        @Valid @RequestBody Metadata input) {
        return store.update(scope, id, revision, input.name(), Objects.requireNonNullElse(input.description(), ""),
                UnaryOperator.identity());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision) {
        store.delete(scope, id, revision);
    }

    @PutMapping("/{id}/graph")
    Architecture replace(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                         @RequestBody ArchitectureGraph graph) {
        return edit(scope, id, revision, previous -> graph);
    }

    private Architecture edit(Scope scope, UUID id, long revision, UnaryOperator<ArchitectureGraph> edit) {
        return store.update(scope, id, revision, null, null, edit);
    }

    @GetMapping("/{id}/nodes/{element}")
    ArchitectureNode getNode(@ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID element) {
        return store.read(scope, id).version().graph().nodes().stream()
                .filter(value -> value.id().equals(element)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/{id}/nodes")
    Architecture addNode(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @Valid @RequestBody ArchitectureNode value) {
        return edit(scope, id, revision, graph ->
                GraphEdits.node(graph, null, value));
    }

    @PutMapping("/{id}/nodes/{element}")
    Architecture replaceNode(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element,
                             @Valid @RequestBody ArchitectureNode value) {
        return edit(scope, id, revision, graph ->
                GraphEdits.node(graph, element, value));
    }

    @DeleteMapping("/{id}/nodes/{element}")
    Architecture removeNode(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element) {
        return edit(scope, id, revision, graph ->
                GraphEdits.node(graph, element, null));
    }

    @GetMapping("/{id}/edges/{element}")
    ArchitectureEdge getEdge(@ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID element) {
        return store.read(scope, id).version().graph().edges().stream()
                .filter(value -> value.id().equals(element)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/{id}/edges")
    Architecture addEdge(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @Valid @RequestBody ArchitectureEdge value) {
        return edit(scope, id, revision, graph ->
                graph.withEdges(GraphEdits.edit(graph.edges(), null, value)));
    }

    @PutMapping("/{id}/edges/{element}")
    Architecture replaceEdge(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element,
                             @Valid @RequestBody ArchitectureEdge value) {
        return edit(scope, id, revision, graph ->
                graph.withEdges(GraphEdits.edit(graph.edges(), element, value)));
    }

    @DeleteMapping("/{id}/edges/{element}")
    Architecture removeEdge(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element) {
        return edit(scope, id, revision, graph ->
                graph.withEdges(GraphEdits.edit(graph.edges(), element, null)));
    }

    @GetMapping("/{id}/groups/{element}")
    ArchitectureGraph.Group getGroup(@ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID element) {
        return store.read(scope, id).version().graph().groups().stream()
                .filter(value -> value.id().equals(element)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping("/{id}/groups")
    Architecture addGroup(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @Valid @RequestBody ArchitectureGraph.Group value) {
        return edit(scope, id, revision, graph ->
                graph.withGroups(GraphEdits.edit(graph.groups(), null, value)));
    }

    @PutMapping("/{id}/groups/{element}")
    Architecture replaceGroup(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element,
                             @Valid @RequestBody ArchitectureGraph.Group value) {
        return edit(scope, id, revision, graph ->
                graph.withGroups(GraphEdits.edit(graph.groups(), element, value)));
    }

    @DeleteMapping("/{id}/groups/{element}")
    Architecture removeGroup(@ModelAttribute Scope scope, @PathVariable UUID id, @RequestParam long revision,
                             @PathVariable UUID element) {
        return edit(scope, id, revision, graph ->
                graph.withGroups(GraphEdits.edit(graph.groups(), element, null)));
    }
}
