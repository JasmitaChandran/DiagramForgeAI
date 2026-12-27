package dev.diagramforge.ai;

import dev.diagramforge.platform.ProjectAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/jobs")
class Jobs {
    private final ProjectAccess access;
    private final JobStore store;
    private final ProjectContext context;
    private final ObjectMapper json;
    private final Semaphore streams = new Semaphore(16);

    Jobs(ProjectAccess access, JobStore store, ObjectMapper json, ProjectContext context) {
        this.context = context;
        this.access = access;
        this.store = store;
        this.json = json;
    }

    enum Kind { ANALYSIS, GENERATION }
    record Request(@NotNull Kind kind, UUID versionId, @Size(max = 4000) String prompt, Proposal.Style style, Boolean rag) {
        Request(Kind kind,UUID versionId,String prompt,Proposal.Style style) {
            this(kind,versionId,prompt,style,null);
        }
        Request {
            if (prompt != null && prompt.length() <= 4000) {
                prompt = java.text.Normalizer.normalize(prompt, java.text.Normalizer.Form.NFC)
                        .replaceAll("(?U)\\s+", " ").strip();
            }
            if (kind == Kind.GENERATION && style == null) style = Proposal.Style.AUTO;
        }
        @AssertTrue public boolean isConsistent() {
            return (kind == Kind.ANALYSIS && versionId != null && prompt == null && style == null && rag == null)
                    || (kind == Kind.GENERATION && versionId == null && prompt != null && !prompt.isBlank()
                        && prompt.codePoints().noneMatch(c -> Character.isISOControl(c)
                                || Character.getType(c) == Character.SURROGATE));
        }
    }
    record Job(UUID id, UUID projectId, String kind, String state, JsonNode result, String failure,
               String correlationId, Instant createdAt, Instant updatedAt,
               @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
               DraftIssue[] diagnostics) {}

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Job submit(@PathVariable UUID project, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Request input) {
        var owner = access.requireOwner(project, jwt);
        return store.submit(project, owner, input, input.kind() == Kind.GENERATION
                ? Boolean.FALSE.equals(input.rag()) ? Proposal.Context.empty("DISABLED")
                : context.lookup(project, jwt, input.prompt()) : null);
    }

    @DeleteMapping("/{id}")
    Job cancel(@PathVariable UUID project, @PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return store.cancel(project, access.requireOwner(project, jwt), id);
    }

    @GetMapping("/{id}")
    Job read(@PathVariable UUID project, @PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return store.get(project, access.requireOwner(project, jwt), id);
    }

    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<StreamingResponseBody> events(@PathVariable UUID project, @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt, @RequestHeader(name = "Last-Event-ID", defaultValue = "0") long after) {
        if (after < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Job job = read(project, id, jwt);
        if (!streams.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Accel-Buffering", "no")
                .contentType(MediaType.TEXT_EVENT_STREAM).body(output -> {
                    try {
                        stream(output, job, after, jwt.getExpiresAt());
                    } finally {
                        streams.release();
                    }
                });
    }

    private void stream(OutputStream out, Job job, long cursor, Instant expiresAt) throws IOException {
        Instant deadline = Instant.now().plusSeconds(25);
        int polls = 0;
        while (Instant.now().isBefore(expiresAt) && Instant.now().isBefore(deadline)) {
            var changes = store.progress(job.id(), cursor);
            for (var change : changes) {
                cursor = change.seq();
                String frame = "id: " + cursor + "\nevent: progress\ndata: " + json.writeValueAsString(change) + "\n\n";
                out.write(frame.getBytes(StandardCharsets.UTF_8));
                out.flush();
                if (change.terminal()) return;
            }
            if (changes.isEmpty() && (job.state().equals("SUCCEEDED") || job.state().equals("FAILED") || job.state().equals("CANCELLED"))) return;
            if (polls++ % 10 == 0) {
                out.write(": keep-alive\n\n".getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
