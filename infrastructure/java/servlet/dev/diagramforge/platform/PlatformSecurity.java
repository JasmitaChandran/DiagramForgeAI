package dev.diagramforge.platform;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.interfaces.RSAPublicKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@Profile("platform")
class PlatformSecurity {

    @Bean
    JwtDecoder jwtDecoder(RSAPublicKey key) {
        var decoder = NimbusJwtDecoder.withPublicKey(key).signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(TokenPolicy.validators());
        return decoder;
    }

    @Bean
    SecurityFilterChain platformChain(HttpSecurity http, JwtDecoder decoder,
                                     @Value("${spring.application.name}") String service) throws Exception {
        return http
                // No ambient cookie or HTTP Basic authentication. Restricted requests require a bearer token.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                            .requestMatchers(HttpMethod.GET, "/api/v1/*/status", "/actuator/health",
                                    "/actuator/prometheus").permitAll();
                    if (service.equals("architecture-service")) {
                        auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll();
                    }
                    auth.requestMatchers("/api/v1/projects", "/api/v1/projects/**").authenticated()
                            .anyRequest().denyAll();
                })
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(decoder))
                        .authenticationEntryPoint((request, response, error) -> problem(response, HttpStatus.UNAUTHORIZED)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, error) -> problem(response, HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, error) -> problem(response, HttpStatus.FORBIDDEN)))
                .build();
    }

    private static void problem(HttpServletResponse response, HttpStatus status) throws IOException {
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setStatus(status.value());
        if (status == HttpStatus.UNAUTHORIZED) response.setHeader("WWW-Authenticate", "Bearer");
        response.getWriter().write("""
                {"type":"about:blank","title":"%s","status":%d,"correlationId":"%s"}
                """.formatted(status.getReasonPhrase(), status.value(), RequestContext.id()));
    }
}
