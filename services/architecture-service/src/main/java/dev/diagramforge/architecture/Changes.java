package dev.diagramforge.architecture;

import dev.diagramforge.architecture.GraphStore.Scope;
import dev.diagramforge.platform.Correlation;
import dev.diagramforge.platform.RequestContext;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.*;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/projects/{project}/architectures/{architecture}/proposals")
class Changes {
    private final ChangeStore store;
    private final RestClient ai;
    private final ObjectMapper json;

    Changes(
            ChangeStore store,
            ObjectMapper json,
            RestClient.Builder builder,
            @Value("${AI_SERVICE_URL:http://127.0.0.1:8082}") String url) {
        this.store = store;
        this.json = json;
        var factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder()
                                .connectTimeout(Duration.ofMillis(500))
                                .followRedirects(HttpClient.Redirect.NEVER)
                                .build());
        factory.setReadTimeout(Duration.ofSeconds(2));
        ai = builder.baseUrl(url).requestFactory(factory).build();
    }

    @ModelAttribute(binding = false)
    Scope scope(@PathVariable UUID project, @AuthenticationPrincipal Jwt user) {
        return new Scope(project, UUID.fromString(user.getSubject()));
    }

    record FromJob(@NotNull UUID jobId) {}

    record Selection(
            @NotEmpty @Size(max = 500) List<@NotNull UUID> operationIds,
            @Size(max = 50) List<@NotNull UUID> acknowledgedDecisions) {}

    // Fetch the authenticated immutable result before starting a local transaction.
    @PostMapping
    ChangeStore.Review open(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody FromJob request) {
        JsonNode job;
        try {
            job =
                    ai.get()
                            .uri(
                                    "/api/v1/projects/{project}/jobs/{job}",
                                    scope.project(),
                                    request.jobId())
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .retrieve()
                            .body(JsonNode.class);
        } catch (HttpClientErrorException.NotFound absent) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (job == null
                || !request.jobId().toString().equals(job.path("id").asString(""))
                || !scope.project().toString().equals(job.path("projectId").asString(""))
                || !"SUCCEEDED".equals(job.path("state").asString(""))
                || !"GENERATION".equals(job.path("kind").asString(""))
                || !job.path("result").has("action"))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        GraphPatch.Plan plan;
        try {
            plan = json.treeToValue(job.path("result"), GraphPatch.Plan.class);
        } catch (tools.jackson.core.JacksonException bad) {
            throw GraphPatch.invalid("INVALID_CHANGE_PLAN");
        }
        return store.open(scope, architecture, request.jobId(), plan);
    }

    @PostMapping("/{id}/preview")
    ChangeStore.Review preview(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @PathVariable UUID id,
            @Valid @RequestBody Selection request) {
        return store.preview(scope, architecture, id, request.operationIds());
    }

    @PostMapping("/{id}/accept")
    Architecture accept(
            @ModelAttribute Scope scope,
            @PathVariable UUID architecture,
            @PathVariable UUID id,
            @Valid @RequestBody Selection request) {
        return store.accept(
                scope, architecture, id, request.operationIds(), request.acknowledgedDecisions());
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(
            @ModelAttribute Scope scope, @PathVariable UUID architecture, @PathVariable UUID id) {
        store.reject(scope, architecture, id);
    }
}
