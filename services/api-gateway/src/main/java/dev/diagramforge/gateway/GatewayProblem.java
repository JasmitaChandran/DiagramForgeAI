package dev.diagramforge.gateway;

import dev.diagramforge.platform.Correlation;
import java.nio.charset.StandardCharsets;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

@Component
@Order(-2)
class GatewayProblem implements WebExceptionHandler {
    static Mono<Void> write(ServerWebExchange exchange, HttpStatus status) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) response.getHeaders().set("WWW-Authenticate", "Bearer");
        String id = exchange.getAttribute(Correlation.HEADER);
        var bytes = """
                {"type":"about:blank","title":"%s","status":%d,"correlationId":"%s"}
                """.formatted(status.getReasonPhrase(), status.value(), id).getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        if (exchange.getResponse().isCommitted()) return Mono.error(failure);
        var status = failure instanceof ResponseStatusException error
                ? HttpStatus.valueOf(error.getStatusCode().value()) : HttpStatus.SERVICE_UNAVAILABLE;
        return write(exchange, status);
    }
}
