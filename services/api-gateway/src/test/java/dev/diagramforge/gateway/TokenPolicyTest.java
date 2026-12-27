package dev.diagramforge.gateway;

import dev.diagramforge.platform.TokenPolicy;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.*;
import static org.junit.jupiter.api.Assertions.*;

class TokenPolicyTest {
    @Test
    void requiresIssuerAudienceSubjectSignatureAndExpiry() throws Exception {
        var keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        var pair = keys.generateKeyPair();
        var encoder = NimbusJwtEncoder.withKeyPair((RSAPublicKey) pair.getPublic(), (RSAPrivateKey) pair.getPrivate()).build();
        var decoder = new SecurityConfig().decoder((RSAPublicKey) pair.getPublic());
        var subject = UUID.randomUUID().toString();
        var now = Instant.now();
        var base = JwtClaimsSet.builder().issuer(TokenPolicy.ISSUER).subject(subject)
                .audience(List.of(TokenPolicy.AUDIENCE)).issuedAt(now.minusSeconds(60));
        var valid = JwtClaimsSet.from(base.build()).expiresAt(now.plusSeconds(60)).build();
        var encoded = encoder.encode(JwtEncoderParameters.from(valid)).getTokenValue();
        assertEquals(subject, decoder.decode(encoded).block().getSubject());
        for (var claims : List.of(base.build(),
                JwtClaimsSet.from(valid).issuer("urn:another").build(),
                JwtClaimsSet.from(valid).audience(List.of("different")).build(),
                JwtClaimsSet.from(valid).subject("invalid").build(),
                JwtClaimsSet.from(valid).expiresAt(now.minusSeconds(1)).build(),
                JwtClaimsSet.from(valid).notBefore(now.plusSeconds(10)).build())) {
            var signed = encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
            assertThrows(JwtException.class, () -> decoder.decode(signed).block());
        }
        var unrelated = new SecurityConfig().decoder((RSAPublicKey) keys.generateKeyPair().getPublic());
        assertThrows(JwtException.class, () -> unrelated.decode(encoded).block());
    }
}
