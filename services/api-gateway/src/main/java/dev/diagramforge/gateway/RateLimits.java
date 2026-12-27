package dev.diagramforge.gateway;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Profile("platform")
class RateLimits {
    private static final RedisScript<Long> COUNT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('EXPIRE', KEYS[1], 60) end
            if count > tonumber(ARGV[1]) then return math.max(1, redis.call('TTL', KEYS[1])) end
            return 0
            """, Long.class);

    private final ReactiveStringRedisTemplate valkey;
    private final int authLimit;
    private final int requestLimit;

    RateLimits(ReactiveStringRedisTemplate valkey, @Value("${AUTH_LIMIT:20}") int authLimit,
               @Value("${REQUEST_LIMIT:120}") int requestLimit) {
        this.valkey = valkey;
        this.authLimit = authLimit;
        this.requestLimit = requestLimit;
    }

    Mono<Void> apply(ServerWebExchange exchange, WebFilterChain chain) {
        var request = exchange.getRequest();
        String path = request.getPath().value();
        if (!path.startsWith("/api/")) return chain.filter(exchange);
        var address = request.getRemoteAddress();
        String ip = address == null ? "unknown" : address.getAddress().getHostAddress();
        boolean login = path.startsWith("/api/v1/auth/");
        Mono<String> identity = login ? Mono.just("auth:" + ip) : ReactiveSecurityContextHolder.getContext()
                .map(context -> "user:" + context.getAuthentication().getName()).defaultIfEmpty("ip:" + ip);
        return identity.flatMap(key -> valkey.execute(COUNT, List.of("df:rate:" + key),
                        List.of(Integer.toString(login ? authLimit : requestLimit))).single())
                .onErrorReturn(-1L)
                .flatMap(wait -> {
                    if (wait < 0) return GatewayProblem.write(exchange, HttpStatus.SERVICE_UNAVAILABLE);
                    if (wait == 0) return chain.filter(exchange);
                    exchange.getResponse().getHeaders().set("Retry-After", Long.toString(wait));
                    return GatewayProblem.write(exchange, HttpStatus.TOO_MANY_REQUESTS);
                });
    }
}
