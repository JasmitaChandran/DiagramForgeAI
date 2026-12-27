package dev.diagramforge.architecture;

import dev.diagramforge.platform.TokenPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("platform")
@RequestMapping("/api/v1/auth")
class IdentityController {
    private final JdbcClient db;
    private final JwtEncoder signer;
    private final long lifetime;
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder("", 16, 600_000,
            Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());

    IdentityController(JdbcClient db, RSAPublicKey publicKey,
                       @Value("${JWT_PRIVATE_KEY:file:/run/secrets/jwt-private.pem}") Resource privateKey,
                       @Value("${JWT_TTL_SECONDS:900}") long lifetime) throws IOException {
        this.db = db;
        if (lifetime < 1 || lifetime > 3600) throw new IllegalArgumentException("Invalid token lifetime");
        this.lifetime = lifetime;
        try (var input = privateKey.getInputStream()) {
            var rsa = RsaKeyConverters.pkcs8().convert(input);
            if (!publicKey.getModulus().equals(rsa.getModulus())) throw new IllegalStateException("JWT key mismatch");
            signer = NimbusJwtEncoder.withKeyPair(publicKey, rsa).algorithm(SignatureAlgorithm.RS256).build();
        }
    }

    record Credentials(@NotBlank @Email @Size(max = 254) String email,
                       @NotBlank @Size(min = 12, max = 128) String password) {
        String canonicalEmail() { return email.toLowerCase(Locale.ROOT); }
        @Override public String toString() { return "Credentials[redacted]"; }
    }
    record Token(String accessToken, String tokenType, long expiresIn) {}

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    Token register(@Valid @RequestBody Credentials input) {
        UUID id = UUID.randomUUID();
        int count = db.sql("insert into architecture.users(id,email,password_hash) values(?,?,?) on conflict do nothing")
                .params(id, input.canonicalEmail(), passwords.encode(input.password())).update();
        if (count != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return token(id);
    }

    @PostMapping("/login")
    Token login(@Valid @RequestBody Credentials input) {
        var account = db.sql("select id,email,password_hash as hash from architecture.users where email=?")
                .param(input.canonicalEmail())
                .query(User.class).optional();
        if (!passwords.matches(input.password(), account.map(User::hash).orElse(dummyHash)) || account.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return token(account.get().id());
    }

    private Token token(UUID subject) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(TokenPolicy.ISSUER).audience(List.of(TokenPolicy.AUDIENCE))
                .subject(subject.toString()).id(UUID.randomUUID().toString())
                .issuedAt(now).notBefore(now).expiresAt(now.plusSeconds(lifetime)).build();
        String value = signer.encode(JwtEncoderParameters.from(claims)).getTokenValue();
        return new Token(value, "Bearer", lifetime);
    }
}
