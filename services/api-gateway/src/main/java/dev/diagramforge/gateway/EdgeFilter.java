package dev.diagramforge.gateway;

import dev.diagramforge.platform.Correlation;
import io.micrometer.tracing.handler.TracingObservationHandler.TracingContext;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.*;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@Order(-300)
class EdgeFilter implements WebFilter {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EdgeFilter.class);
    private final java.util.concurrent.Semaphore uploads = new java.util.concurrent.Semaphore(4);
    private final CorsConfiguration cors = new CorsConfiguration();
    private final int maxBytes;

    EdgeFilter(@Value("${CORS_ORIGINS:http://127.0.0.1:5173}") String origins,
               @Value("${MAX_REQUEST_BYTES:131072}") int maxBytes) {
        if (maxBytes < 1 || maxBytes > 1048576) throw new IllegalArgumentException("Invalid maximum request size");
        this.maxBytes = maxBytes;
        var allow = Arrays.stream(origins.split(",")).map(String::strip).filter(s -> !s.isBlank()).toList();
        if (allow.contains("*")) throw new IllegalArgumentException("Set explicit CORS origins");
        cors.setAllowedOrigins(allow);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", Correlation.HEADER, "Last-Event-ID"));
        cors.setExposedHeaders(List.of(Correlation.HEADER, "Retry-After"));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var request = exchange.getRequest();
        var headers = request.getHeaders();
        var response = exchange.getResponse();
        String id = Correlation.resolve(headers.getFirst(Correlation.HEADER));
        exchange.getAttributes().put(Correlation.HEADER, id);
        response.beforeCommit(() -> {
            response.getHeaders().set(Correlation.HEADER, id);
            if (request.getPath().value().startsWith("/api/")) {
                var entry = log.atInfo().addKeyValue("correlationId", id)
                        .addKeyValue("method", request.getMethod().name())
                        .addKeyValue("status", response.getStatusCode() == null ? 200 : response.getStatusCode().value());
                // beforeCommit may run on a different Reactor thread. Use the actual server
                // observation, never a raw client header or an unrelated thread-local span.
                ServerRequestObservationContext.findCurrent(exchange.getAttributes())
                        .map(observation -> observation.<TracingContext>get(TracingContext.class))
                        .map(TracingContext::getSpan)
                        .ifPresent(span -> entry.addKeyValue("traceId", span.context().traceId())
                                .addKeyValue("spanId", span.context().spanId()));
                entry.log("Gateway response");
            }
            return Mono.empty();
        });
        // All API path segments are literal, including branch names. Reject ambiguous aliases
        // before path matching, rate bucket selection or proxy normalization can disagree.
        String path = request.getURI().getRawPath();
        if (path.contains("%") || path.contains(";") || path.contains("//") || path.contains("/../")
                || path.contains("/./") || headers.getOrEmpty(HttpHeaders.AUTHORIZATION).size() > 1)
            return GatewayProblem.write(exchange, HttpStatus.BAD_REQUEST);
        if (CorsUtils.isCorsRequest(request)) {
            boolean preflight = CorsUtils.isPreFlightRequest(request);
            var origin = cors.checkOrigin(headers.getOrigin());
            var method = preflight ? headers.getAccessControlRequestMethod() : request.getMethod();
            var requested = headers.getAccessControlRequestHeaders();
            var allowed = cors.checkHeaders(requested);
            if (origin == null || cors.checkHttpMethod(method) == null ||
                    (preflight && (allowed == null || allowed.size() != requested.size()))) {
                return GatewayProblem.write(exchange, HttpStatus.FORBIDDEN);
            }
            var out = response.getHeaders();
            out.setVary(List.of("Origin", "Access-Control-Request-Headers", "Access-Control-Request-Method"));
            out.setAccessControlAllowOrigin(origin);
            out.setAccessControlExposeHeaders(cors.getExposedHeaders());
            if (preflight) {
                out.setAccessControlAllowMethods(List.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE));
                out.setAccessControlAllowHeaders(allowed);
                response.setStatusCode(HttpStatus.NO_CONTENT);
                return response.setComplete();
            }
        }
        int limit = request.getMethod() == HttpMethod.POST && request.getPath().value()
                .matches("/api/v1/projects/[a-fA-F0-9-]{36}/documents/upload") ? 2112 * 1024 : maxBytes;
        if (headers.getContentLength() > limit) return GatewayProblem.write(exchange, HttpStatus.CONTENT_TOO_LARGE);
        var sanitized = request.mutate().headers(h -> {
            h.set(Correlation.HEADER, id);
            h.remove("X-User-Id");
            h.remove("X-Project-Id");
            h.remove("X-Forwarded-For");
            h.remove("Forwarded");
            h.remove("X-Forwarded-Host");
            h.remove("X-Forwarded-Proto");
            h.remove("X-Forwarded-Prefix");
            h.remove("X-Forwarded-Port");
            h.remove("baggage");
        }).build();
        if (headers.getContentLength() <= 0 && !headers.containsHeader(HttpHeaders.TRANSFER_ENCODING)
                && request.getMethod() == HttpMethod.GET) {
            return chain.filter(exchange.mutate().request(sanitized).build());
        }
        // Buffer only bounded requests, including chunked uploads. Response streams are never joined.
        boolean upload = limit > maxBytes;
        if (upload && !uploads.tryAcquire()) {
            response.getHeaders().set("Retry-After", "2");
            return GatewayProblem.write(exchange, HttpStatus.TOO_MANY_REQUESTS);
        }
        return DataBufferUtils.join(request.getBody(), limit)
                .map(buffer -> {
                    try {
                        byte[] data = new byte[buffer.readableByteCount()];
                        buffer.read(data);
                        return data;
                    } finally {
                        DataBufferUtils.release(buffer);
                    }
                }).defaultIfEmpty(new byte[0]).timeout(Duration.ofSeconds(10))
                .flatMap(data -> {
                    var bounded = new ServerHttpRequestDecorator(sanitized) {
                        @Override public HttpHeaders getHeaders() {
                            var h = new HttpHeaders();
                            h.putAll(super.getHeaders());
                            h.remove(HttpHeaders.TRANSFER_ENCODING);
                            h.setContentLength(data.length);
                            return h;
                        }
                        @Override public Flux<DataBuffer> getBody() {
                            return Flux.defer(() -> Flux.just(response.bufferFactory().wrap(data)));
                        }
                    };
                    return chain.filter(exchange.mutate().request(bounded).build());
                })
                .doFinally(signal -> { if (upload) uploads.release(); })
                .onErrorResume(DataBufferLimitException.class, e -> GatewayProblem.write(exchange, HttpStatus.CONTENT_TOO_LARGE));
    }
}
