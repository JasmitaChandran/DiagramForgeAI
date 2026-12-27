package dev.diagramforge.gateway;

import dev.diagramforge.platform.TokenPolicy;
import java.security.interfaces.RSAPublicKey;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    private static final String COLLECTION = "/api/v1/projects/*/architectures";
    private static final String ITEM = COLLECTION + "/*";
    private static final String ELEMENT = ITEM + "/{kind:nodes|edges|groups}/*";

    @Bean
    @Profile("platform")
    ReactiveJwtDecoder decoder(RSAPublicKey key) {
        var decoder = NimbusReactiveJwtDecoder.withPublicKey(key).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(TokenPolicy.validators());
        return decoder;
    }

    @Bean
    SecurityWebFilterChain security(ServerHttpSecurity http, ObjectProvider<RateLimits> limits,
                                    ObjectProvider<ReactiveJwtDecoder> decoders) {
        var limiter = limits.getIfAvailable();
        if (limiter != null) {
            http.addFilterAfter(limiter::apply, SecurityWebFiltersOrder.AUTHENTICATION)
                    .oauth2ResourceServer(o -> o.jwt(j -> j.jwtDecoder(decoders.getObject()))
                            .authenticationEntryPoint((ex, err) -> GatewayProblem.write(ex, HttpStatus.UNAUTHORIZED)));
        }
        return http
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .csrf(csrf -> csrf.disable())
                .authorizeExchange(auth -> {
                    auth.pathMatchers(HttpMethod.GET, StatusController.PATH, "/api/v1/architecture/status",
                            "/api/v1/ai/status", "/api/v1/knowledge/status",
                            "/actuator/health", "/actuator/prometheus").permitAll();
                    if (limiter != null) {
                        auth.pathMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                                .pathMatchers(HttpMethod.GET, "/api/v1/projects", "/api/v1/projects/*",
                                        "/api/v1/projects/*/jobs/*", "/api/v1/projects/*/jobs/*/events",
                                        "/api/v1/projects/*/documents", "/api/v1/projects/*/documents/*",
                                        "/api/v1/projects/*/documents/*/chunks/*", "/api/v1/projects/*/versions/*",
                                        ITEM + "/{view:timeline|branches|compare|decisions}", ITEM + "/branches/*", ITEM + "/decisions/*/history",
                                        ITEM + "/drift/proposals", ITEM + "/drift/proposals/*", ITEM + "/workflows", ITEM + "/documentation/exports",
                                        COLLECTION, ITEM, ITEM + "/export", ITEM + "/versions/*", ELEMENT).authenticated()
                                .pathMatchers(HttpMethod.POST, "/api/v1/projects", "/api/v1/projects/*/jobs", "/api/v1/projects/*/jobs/ground", "/api/v1/projects/*/jobs/modify",
                                        "/api/v1/projects/*/jobs/explain", "/api/v1/projects/*/jobs/documentation", ITEM + "/documentation/exports", "/api/v1/projects/*/jobs/decision", ITEM + "/audit", ITEM + "/simulate",
                                        ITEM + "/{write:branches|commits|restore|merge|decisions}", ITEM + "/merge/preview",
                                        "/api/v1/projects/*/documents/decisions",
                                        ITEM + "/drift", ITEM + "/drift/proposals", ITEM + "/drift/proposals/*/resolve",
                                        ITEM + "/workflows", ITEM + "/workflows/playback",
                                        ITEM + "/proposals", ITEM + "/proposals/*/{action:accept|preview|reject}",
                                        "/api/v1/projects/*/documents", "/api/v1/projects/*/documents/upload",
                                        "/api/v1/projects/*/documents/search", "/api/v1/projects/*/documents/*/reindex",
                                        "/api/v1/projects/*/versions",
                                        COLLECTION, COLLECTION + "/import", COLLECTION + "/validate",
                                        ITEM + "/nodes", ITEM + "/edges", ITEM + "/groups").authenticated()
                                .pathMatchers(HttpMethod.PUT, "/api/v1/projects/*", ITEM, ITEM + "/graph", ITEM + "/workflows/*", ELEMENT)
                                        .authenticated()
                                .pathMatchers(HttpMethod.DELETE, "/api/v1/projects/*", "/api/v1/projects/*/jobs/*", "/api/v1/projects/*/documents/*", ITEM, ITEM + "/workflows/*", ELEMENT).authenticated();
                    }
                    auth.anyExchange().denyAll();
                })
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((ex, err) -> GatewayProblem.write(ex,
                                limiter != null && ex.getRequest().getPath().value().startsWith("/api/v1/projects")
                                        ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN))
                        .accessDeniedHandler((ex, err) -> GatewayProblem.write(ex, HttpStatus.FORBIDDEN)))
                .build();
    }
}
