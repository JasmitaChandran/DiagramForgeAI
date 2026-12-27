package dev.diagramforge.platform;

import java.io.IOException;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;

@Configuration(proxyBeanMethods = false)
@Profile("platform")
public class TokenPolicy {
    public static final String ISSUER = "urn:diagramforge:architecture";
    public static final String AUDIENCE = "diagramforge-api";

    @Bean
    RSAPublicKey verificationKey(@Value("${JWT_PUBLIC_KEY:file:/run/secrets/jwt-public.pem}") Resource key)
            throws IOException {
        try (var input = key.getInputStream()) {
            return RsaKeyConverters.x509().convert(input);
        }
    }

    public static OAuth2TokenValidator<Jwt> validators() {
        var timestamp = new JwtTimestampValidator(Duration.ZERO);
        timestamp.setAllowEmptyExpiryClaim(false);
        return new DelegatingOAuth2TokenValidator<>(timestamp, new JwtIssuerValidator(ISSUER),
                new JwtAudienceValidator(AUDIENCE), new JwtClaimValidator<String>("sub", TokenPolicy::validSubject));
    }

    private static boolean validSubject(String value) {
        try {
            return value != null && UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
