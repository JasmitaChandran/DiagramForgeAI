package dev.diagramforge.gateway;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
final class UnavailableController {
    @RequestMapping("/internal/unavailable")
    Mono<Void> unavailable(ServerWebExchange exchange) {
        return GatewayProblem.write(exchange, HttpStatus.SERVICE_UNAVAILABLE);
    }
}
