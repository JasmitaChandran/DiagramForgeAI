package dev.diagramforge.knowledge;

import dev.diagramforge.platform.ProjectAccess;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/documents")
class Documents {
    private final ProjectAccess access;
    private final DocumentStore documents;
    private final Retrieval retrieval;

    Documents(ProjectAccess access, DocumentStore documents, Retrieval retrieval) {
        this.access = access;
        this.documents = documents;
        this.retrieval = retrieval;
    }

    record Scope(UUID project, UUID owner) {}

    @ModelAttribute(binding = false)
    Scope scope(@PathVariable UUID project, @AuthenticationPrincipal Jwt jwt) {
        return new Scope(project, access.requireOwner(project, jwt));
    }

    record DecisionSearch(
            UUID architectureId,
            @NotNull @Size(max = 1000) String query,
            @Min(1) @Max(50) int topK) {}

    record DecisionHit(
            UUID architectureId,
            UUID decisionId,
            UUID versionId,
            long revision,
            String title,
            String excerpt) {}

    @PostMapping("/decisions")
    List<DecisionHit> decisions(
            @ModelAttribute Scope scope, @Valid @RequestBody DecisionSearch search) {
        return documents.decisions(scope, search);
    }

    record Upload(
            @NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 32000) String content) {}

    record Document(
            UUID id,
            UUID projectId,
            String title,
            String content,
            String state,
            String filename,
            int revision,
            String contentHash,
            String modelVersion,
            Instant indexedAt,
            String stage,
            String failure,
            int chunks) {}

    record Summary(UUID id, String title, String state) {}

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Document upload(@ModelAttribute Scope scope, @Valid @RequestBody Upload input) {
        if (input.content.contains("\u0000") || input.title.contains("\u0000"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String name = input.title.strip().replaceAll("[^\\p{L}\\p{N} ._-]", "_");
        name = name.substring(0, Math.min(name.length(), 185)) + ".md";
        return documents.create(
                scope,
                input.title,
                name,
                input.content.getBytes(StandardCharsets.UTF_8),
                input.content);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    Document uploadFile(@ModelAttribute Scope scope, @RequestPart("file") MultipartFile file)
            throws java.io.IOException {
        String name = file.getOriginalFilename();
        byte[] bytes = file.getBytes();
        try {
            Extraction.extension(name, bytes);
        } catch (IllegalArgumentException bad) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return documents.create(scope, name, name, bytes, "");
    }

    @GetMapping
    List<Summary> list(@ModelAttribute Scope scope, @RequestParam(defaultValue = "0") int offset) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return documents.list(scope, offset);
    }

    @GetMapping("/{id}")
    Document read(@ModelAttribute Scope scope, @PathVariable UUID id) {
        return documents.read(scope, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@ModelAttribute Scope scope, @PathVariable UUID id) {
        documents.remove(scope, id);
    }

    @PostMapping("/{id}/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Document reindex(@ModelAttribute Scope scope, @PathVariable UUID id) {
        return documents.reindex(scope, id);
    }

    @PostMapping("/search")
    Retrieval.Result search(
            @ModelAttribute Scope scope, @Valid @RequestBody Retrieval.Query request) {
        return retrieval.search(scope, request);
    }

    @GetMapping("/{id}/chunks/{chunk}")
    Retrieval.Hit evidence(
            @ModelAttribute Scope scope, @PathVariable UUID id, @PathVariable UUID chunk) {
        return retrieval.evidence(scope, id, chunk);
    }

    // Retain the original internal v1 context shape during rolling upgrades.
    @PostMapping("/context")
    List<Map<String, String>> context(
            @ModelAttribute Scope scope, @Valid @RequestBody Retrieval.Query request) {
        return retrieval.search(scope, request).hits().stream()
                .limit(3)
                .map(
                        h ->
                                Map.of(
                                        "key",
                                        h.key(),
                                        "documentId",
                                        h.documentId().toString(),
                                        "documentRevision",
                                        h.documentRevision(),
                                        "chunkId",
                                        h.chunkId().toString(),
                                        "title",
                                        h.title(),
                                        "excerpt",
                                        h.excerpt()))
                .toList();
    }
}
