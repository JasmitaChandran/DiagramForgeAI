package dev.diagramforge.ai;

import dev.diagramforge.platform.Correlation;
import dev.diagramforge.platform.RequestContext;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

@Component
@Profile("platform")
class ProjectContext {
    private final RestClient knowledge;

    ProjectContext(
            RestClient.Builder builder,
            @Value("${KNOWLEDGE_SERVICE_URL:http://127.0.0.1:8083}") String url) {
        var http =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(400))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        knowledge = builder.baseUrl(url).requestFactory(factory).build();
    }

    record DecisionHit(
            UUID architectureId,
            UUID decisionId,
            UUID versionId,
            long revision,
            String title,
            String excerpt) {}

    List<UUID> recall(UUID project, Jwt jwt, UUID architecture, String prompt) {
        try {
            var response =
                    knowledge
                            .post()
                            .uri("/api/v1/projects/{id}/documents/decisions", project)
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .body(
                                    Map.of(
                                            "architectureId",
                                            architecture,
                                            "query",
                                            prompt,
                                            "topK",
                                            8))
                            .retrieve()
                            .body(DecisionHit[].class);
            if (response != null)
                return Arrays.stream(response)
                        .filter(Objects::nonNull)
                        .filter(hit -> architecture.equals(hit.architectureId()))
                        .map(DecisionHit::decisionId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .limit(8)
                        .toList();
        } catch (org.springframework.web.client.RestClientException unavailable) {
            // The saved graph is authoritative even during indexing lag or knowledge outages.
        }
        return List.of();
    }

    record Response(String mode, long latencyMs, int characters, List<Proposal.Source> hits) {}

    Proposal.Context lookup(UUID project, Jwt jwt, String prompt) {

        try {
            var response =
                    knowledge
                            .post()
                            .uri("/api/v1/projects/{id}/documents/search", project)
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .body(
                                    Map.of(
                                            "query", prompt, "mode", "HYBRID", "topK", 5, "budget",
                                            1100, "rerank", true))
                            .retrieve()
                            .body(Response.class);
            if (response == null || response.hits() == null || response.hits().size() > 5)
                return Proposal.Context.empty("UNAVAILABLE");
            Set<String> keys = new HashSet<>();
            Set<UUID> chunks = new HashSet<>();
            int characters = 0;
            for (var source : response.hits()) {
                if (source == null
                        || source.documentRevision() == null
                        || source.key() == null
                        || !source.key().matches("D[1-5]")
                        || !keys.add(source.key())
                        || source.documentId() == null
                        || source.chunkId() == null
                        || source.excerpt() == null
                        || source.excerpt().length() > 224
                        || !source.documentRevision().matches("[1-9][0-9]*"))
                    return Proposal.Context.empty("UNAVAILABLE");
                var chunk = UUID.fromString(source.chunkId());
                characters += source.excerpt().length();
                if (!chunk.toString().equals(source.chunkId())
                        || !chunks.add(chunk)
                        || source.excerpt().isBlank()
                        || characters > 1100) return Proposal.Context.empty("UNAVAILABLE");
            }
            if (characters != response.characters()
                    || response.latencyMs() < 0
                    || !Set.of("LEXICAL", "HYBRID").contains(Objects.toString(response.mode(), "")))
                return Proposal.Context.empty("UNAVAILABLE");
            return new Proposal.Context(
                    response.hits().isEmpty() ? "NO_MATCH" : "RETRIEVED",
                    response.hits(),
                    response.mode(),
                    response.latencyMs());
        } catch (org.springframework.web.client.RestClientException
                | IllegalArgumentException unavailable) {
            return Proposal.Context.empty("UNAVAILABLE");
        }
    }
}
