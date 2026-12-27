package dev.diagramforge.ai;

import dev.diagramforge.platform.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

/**
 * Read-only evidence proposal for a saved head. Only the owner can submit the reviewed change to
 * architecture.
 */
@RestController
@Profile("platform")
class EvidenceChanges {
    private final ProjectAccess access;
    private final JobStore jobs;
    private final ProjectContext context;
    private final RestClient architecture;

    EvidenceChanges(
            ProjectAccess access,
            ProjectContext context,
            JobStore jobs,
            RestClient.Builder builder,
            @Value("${ARCHITECTURE_SERVICE_URL:http://127.0.0.1:8081}") String url) {
        this.access = access;
        this.jobs = jobs;
        this.context = context;
        var factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder()
                                .connectTimeout(Duration.ofMillis(500))
                                .followRedirects(HttpClient.Redirect.NEVER)
                                .build());
        factory.setReadTimeout(Duration.ofSeconds(1));
        architecture = builder.baseUrl(url).requestFactory(factory).build();
    }

    record Request(
            @NotNull UUID architectureId,
            @NotNull @Min(0) Long revision,
            @NotBlank @Size(max = 1000) @Pattern(regexp = "[^\\p{Cntrl}]+") String query,
            Boolean review) {}

    record Changes(
            long revision,
            Proposal.Context context,
            List<String> warnings,
            Map<UUID, List<Proposal.Reference>> additions,
            List<UUID> edges,
            Map<String, Integer> retry,
            Proposal.Decision decision,
            UUID jobId,
            List<UUID> decisionConflicts) {}

    record DocumentationRequest(
            @NotNull UUID architectureId, @NotNull UUID versionId, @NotNull UUID nodeId) {}

    @PostMapping("/api/v1/projects/{project}/jobs/documentation")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Jobs.Job document(
            @PathVariable UUID project,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody DocumentationRequest input) {
        var owner = access.requireOwner(project, jwt);
        JsonNode version;
        try {
            version =
                    architecture
                            .get()
                            .uri(
                                    "/api/v1/projects/{project}/architectures/{id}/versions/{version}",
                                    project,
                                    input.architectureId(),
                                    input.versionId())
                            .headers(headers -> headers.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .retrieve()
                            .body(JsonNode.class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (version == null
                || !version.path("id").asString("").equals(input.versionId().toString()))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var facts = DocumentationNarrative.resolve(version.path("graph"), input.nodeId());
        var source = new FindingExplanation.Source(input.versionId(), input.nodeId(), null, facts);
        return jobs.submit(
                project,
                owner,
                new Jobs.Request(Jobs.Kind.GENERATION, null, "Summarize saved component", null),
                new Proposal.Context("DISABLED", List.of(), null, null, null, null, source));
    }

    @PostMapping("/api/v1/projects/{project}/jobs/explain")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Jobs.Job explain(
            @PathVariable UUID project,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody FindingExplanation.Request input) {
        var owner = access.requireOwner(project, jwt);
        var body = input.body();
        JsonNode report;
        try {
            report =
                    architecture
                            .post()
                            .uri(
                                    "/api/v1/projects/{project}/architectures/{id}/{report}",
                                    project,
                                    input.architectureId(),
                                    input.kind() == FindingExplanation.Kind.AUDIT
                                            ? "audit"
                                            : "simulate")
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .body(body)
                            .retrieve()
                            .body(JsonNode.class);
        } catch (HttpClientErrorException error) {
            throw new ResponseStatusException(error.getStatusCode());
        } catch (RestClientException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (report == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var source = FindingExplanation.resolve(input, report);
        return jobs.submit(
                project,
                owner,
                new Jobs.Request(
                        Jobs.Kind.GENERATION, null, "Explain one deterministic finding", null),
                new Proposal.Context("DISABLED", List.of(), null, null, null, null, source));
    }

    record DecisionRequest(
            @NotNull UUID architectureId,
            @NotNull UUID baseVersionId,
            @NotNull @Min(0) Long revision,
            @NotNull UUID nodeId,
            @NotBlank @Size(max = 1000) String question) {}

    @PostMapping("/api/v1/projects/{project}/jobs/decision")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Jobs.Job decision(
            @PathVariable UUID project,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody DecisionRequest input) {
        var owner = access.requireOwner(project, jwt);
        var head = head(project, jwt, input.architectureId, input.revision);
        if (!input.baseVersionId.toString().equals(head.path("version").path("id").asString()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        var request = new Jobs.Request(Jobs.Kind.GENERATION, null, input.question, null);
        if (!request.isConsistent()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        for (var n : head.path("version").path("graph").path("nodes"))
            if (n.path("id").asString().equals(input.nodeId.toString())) {
                var source =
                        new DecisionDraft.Target(
                                input.baseVersionId,
                                input.nodeId,
                                n.path("displayName").asString(),
                                n.path("componentType").asString(),
                                n.path("technology").asString(""));
                return jobs.submit(
                        project,
                        owner,
                        request,
                        new Proposal.Context(
                                "DISABLED", List.of(), null, null, null, null, null, source));
            }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    record Modify(
            @NotNull UUID architectureId,
            @NotNull UUID baseVersionId,
            @NotNull @Min(0) Long revision,
            @NotBlank @Size(max = 1000) @Pattern(regexp = "[^\\p{Cntrl}]+")
                    String requestedChange) {}

    @PostMapping("/api/v1/projects/{project}/jobs/modify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Jobs.Job modify(
            @PathVariable UUID project,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody Modify input) {
        var owner = access.requireOwner(project, jwt);
        var head = head(project, jwt, input.architectureId, input.revision);
        if (!input.baseVersionId.toString().equals(head.path("version").path("id").asString()))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        var request = new Jobs.Request(Jobs.Kind.GENERATION, null, input.requestedChange, null);
        if (!request.isConsistent()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var base =
                ChangePlanning.choices(
                                input.architectureId,
                                input.baseVersionId,
                                input.revision,
                                head.path("version").path("graph"),
                                request.prompt())
                        .recall(
                                head.path("version").path("graph"),
                                context.recall(
                                        project, jwt, input.architectureId, request.prompt()),
                                request.prompt());
        var evidence = context.lookup(project, jwt, request.prompt());
        return jobs.submit(
                project,
                owner,
                request,
                new Proposal.Context(
                        evidence.status(),
                        evidence.sources(),
                        evidence.mode(),
                        evidence.latencyMs(),
                        null,
                        base));
    }

    @PostMapping("/api/v1/projects/{project}/jobs/ground")
    Changes propose(
            @PathVariable UUID project,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody Request input) {
        var owner = access.requireOwner(project, jwt);
        var head = head(project, jwt, input.architectureId, input.revision);
        var evidence = context.lookup(project, jwt, input.query);
        var policy = Grounding.inspect(evidence, input.query);
        var graph = head.path("version").path("graph");
        var changes = new LinkedHashMap<UUID, List<Proposal.Reference>>();
        var edges = new ArrayList<UUID>();
        if (!policy.messaging().isEmpty() && policy.warnings().isEmpty()) {
            for (var node : graph.path("nodes"))
                if (node.path("componentType").asString("").equals("MESSAGE_BROKER")) {
                    var refs =
                            policy.messaging().stream()
                                    .filter(
                                            s -> {
                                                for (var ref : node.path("evidenceReferences"))
                                                    if (s.chunkId()
                                                            .equals(
                                                                    ref.path("chunkId")
                                                                            .asString("")))
                                                        return false;
                                                return true;
                                            })
                                    .map(Proposal.Source::reference)
                                    .toList();
                    changes.put(UUID.fromString(node.path("id").asString()), refs);
                }
            for (var edge : graph.path("edges"))
                if (policy.retry() != null
                        && Set.of("ASYNCHRONOUS", "EVENT_DRIVEN")
                                .contains(edge.path("communicationType").asString(""))
                        && (changes.containsKey(
                                        UUID.fromString(edge.path("sourceNodeId").asString()))
                                || changes.containsKey(
                                        UUID.fromString(edge.path("targetNodeId").asString()))))
                    edges.add(UUID.fromString(edge.path("id").asString()));
        }
        // Replaying the same evidence on an already grounded head must not append duplicate
        // decisions.
        for (var existing : graph.path("decisions")) {
            if (Set.of("REJECTED", "SUPERSEDED").contains(existing.path("status").asString("")))
                continue;
            if (changes.values().stream().anyMatch(refs -> !refs.isEmpty())) break;
            var chunks = new HashSet<String>();
            existing.path("evidenceReferences")
                    .forEach(ref -> chunks.add(ref.path("chunkId").asString("")));
            if (!policy.messaging().stream().allMatch(s -> chunks.contains(s.chunkId()))) continue;
            boolean aligned = true;
            for (var edge : graph.path("edges")) {
                if (edges.contains(UUID.fromString(edge.path("id").asString()))) {
                    var retry = edge.path("retryPolicy");
                    if (retry.path("maxAttempts").asInt(-1) != policy.retry().get("maxAttempts")
                            || retry.path("backoffMs").asInt(-1) != policy.retry().get("backoffMs"))
                        aligned = false;
                }
            }
            if (aligned) {
                changes.clear();
                edges.clear();
                break;
            }
        }
        var brokers = List.copyOf(changes.keySet());
        var conflicts = new ArrayList<UUID>();
        if (!edges.isEmpty()) {
            var recalled = context.recall(project, jwt, input.architectureId, input.query);
            for (var adr : graph.path("decisions")) {
                if (!"ACCEPTED".equals(adr.path("status").asString())) continue;
                var decisionId = UUID.fromString(adr.path("id").asString());
                boolean relevant = adr.path("nodeIds").isEmpty() || recalled.contains(decisionId);
                for (var node : adr.path("nodeIds"))
                    if (brokers.contains(UUID.fromString(node.asString()))) relevant = true;
                var text =
                        String.join(
                                " ",
                                adr.path("title").asString(""),
                                adr.path("decision").asString(""),
                                adr.path("rationale").asString(""),
                                adr.path("constraints").asString(""));
                if (relevant
                        && text.matches(
                                "(?is).*\\b(retry|retries|attempts?|redelivery|backoff|dead.letter|dlq)\\b.*"))
                    conflicts.add(decisionId);
            }
        }
        UUID jobId = null;
        if (conflicts.isEmpty() && !brokers.isEmpty() && Boolean.TRUE.equals(input.review)) {
            var target =
                    new Proposal.ReviewTarget(
                            input.architectureId,
                            input.revision,
                            brokers,
                            edges.size(),
                            policy.retry());
            var context =
                    new Proposal.Context(
                            evidence.status(),
                            policy.messaging(),
                            evidence.mode(),
                            evidence.latencyMs(),
                            target);
            jobId =
                    jobs.submit(
                                    project,
                                    owner,
                                    new Jobs.Request(Jobs.Kind.GENERATION, null, input.query, null),
                                    context)
                            .id();
        }
        return new Changes(
                input.revision,
                evidence,
                policy.warnings(),
                changes,
                edges,
                policy.retry(),
                changes.isEmpty() ? null : policy.decision(brokers),
                jobId,
                conflicts);
    }

    private JsonNode head(UUID project, Jwt jwt, UUID id, long revision) {
        JsonNode head;
        try {
            head =
                    architecture
                            .get()
                            .uri("/api/v1/projects/{p}/architectures/{id}", project, id)
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .retrieve()
                            .body(JsonNode.class);
        } catch (HttpClientErrorException missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (head == null || head.path("branch").path("revision").asLong(-1) != revision)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return head;
    }
}
