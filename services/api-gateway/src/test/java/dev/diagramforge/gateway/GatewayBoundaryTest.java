package dev.diagramforge.gateway;

import static org.junit.jupiter.api.Assertions.*;

import dev.diagramforge.platform.Correlation;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import reactor.core.publisher.Flux;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.UUID;

class GatewayBoundaryTest {
    private final ReactiveWebApplicationContextRunner runner =
            new ReactiveWebApplicationContextRunner()
                    .withUserConfiguration(EdgeFilter.class)
                    .withPropertyValues("MAX_REQUEST_BYTES=256");

    @Test
    void failsStartupWithUnsafeConfiguration() {
        for (String property :
                new String[] {"MAX_REQUEST_BYTES=0", "MAX_REQUEST_BYTES=1048577", "CORS_ORIGINS=*"})
            runner.withPropertyValues(property)
                    .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    void rejectsNonCanonicalPathsBeforeChoosingRateBucketsAndReplacesInvalidCorrelationIds() {
        runner.run(
                context -> {
                    for (String path :
                            new String[] {
                                "/api/v1/auth/login;extra",
                                "/api/v1/%61uth/login",
                                "/api//v1/auth/login"
                            }) {
                        var exchange =
                                MockServerWebExchange.from(
                                        MockServerHttpRequest.method(
                                                        org.springframework.http.HttpMethod.POST,
                                                        java.net.URI.create(path))
                                                .header(Correlation.HEADER, "unexpected value")
                                                .build());
                        context.getBean(EdgeFilter.class)
                                .filter(exchange, next -> fail("Unexpected route"))
                                .block(Duration.ofSeconds(2));
                        var response = exchange.getResponse();
                        assertEquals(400, response.getStatusCode().value(), path);
                        var id = response.getHeaders().getFirst(Correlation.HEADER);
                        assertDoesNotThrow(() -> UUID.fromString(id));
                        assertEquals(
                                id,
                                new JsonMapper()
                                        .readTree(response.getBodyAsString().block())
                                        .path("correlationId")
                                        .asString());
                    }
                });
    }

    @Test
    void chunkedBodyIsBoundedBeforeRouting() {
        runner.run(
                context -> {
                    var buffers = DefaultDataBufferFactory.sharedInstance;
                    var exchange =
                            MockServerWebExchange.from(
                                    MockServerHttpRequest.post("/api/v1/projects")
                                            .body(
                                                    Flux.just(
                                                            buffers.wrap(new byte[256]),
                                                            buffers.wrap(new byte[1]))));
                    context.getBean(EdgeFilter.class)
                            .filter(exchange, next -> fail("Unexpected route"))
                            .block(Duration.ofSeconds(2));
                    assertEquals(413, exchange.getResponse().getStatusCode().value());
                });
    }
}
