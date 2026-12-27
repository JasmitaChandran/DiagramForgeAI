package dev.diagramforge.platform;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Component
@Profile("platform")
public class ProjectAccess {
    private final RestClient architecture;
    private final Bulkhead capacity = Bulkhead.of("ownership", BulkheadConfig.custom()
            .maxConcurrentCalls(8).maxWaitDuration(Duration.ZERO).build());
    private final Retry retry = Retry.of("ownership", RetryConfig.custom().maxAttempts(2)
            .waitDuration(Duration.ofMillis(75)).retryExceptions(ResourceAccessException.class,
                    HttpServerErrorException.class).build());
    private final CircuitBreaker breaker = CircuitBreaker.of("ownership", CircuitBreakerConfig.custom()
            .minimumNumberOfCalls(5).slidingWindowSize(20).waitDurationInOpenState(Duration.ofSeconds(10))
            .ignoreExceptions(HttpClientErrorException.class).build());

    public ProjectAccess(RestClient.Builder builder,
                         @Value("${ARCHITECTURE_SERVICE_URL:http://127.0.0.1:8081}") String baseUrl) {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(400))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(Duration.ofMillis(900));
        architecture = builder.baseUrl(baseUrl).requestFactory(requests).build();
    }

    public UUID requireOwner(UUID project, Jwt jwt) {
        try {
            var response = capacity.executeSupplier(() -> breaker.executeSupplier(() -> retry.executeSupplier(() ->
                    architecture.get().uri("/api/v1/projects/{id}", project)
                            .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
                            .header(Correlation.HEADER, RequestContext.id())
                            .retrieve().toEntity(JsonNode.class))));
            if (response.getStatusCode() != HttpStatus.OK || response.getBody() == null ||
                    !project.toString().equals(response.getBody().path("id").asString(""))) {
                throw new IllegalStateException("Unexpected project verification response");
            }
            return UUID.fromString(jwt.getSubject());
        } catch (HttpClientErrorException rejected) {
            throw new ResponseStatusException(rejected.getStatusCode().value() == 401
                    ? HttpStatus.UNAUTHORIZED : HttpStatus.NOT_FOUND);
        } catch (RuntimeException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}
