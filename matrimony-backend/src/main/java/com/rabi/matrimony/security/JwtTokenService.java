package com.rabi.matrimony.security;

import com.rabi.matrimony.constants.AccountRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class JwtTokenService {

    private static final String ISSUER = "https://together-matrimony.local/auth";
    private static final String AUDIENCE = "matrimony-api";
    private static final String ACCESS = "access";

    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Duration lifetime;

    JwtTokenService(@Value("${app.auth.jwt-key:}") String configuredKey,
                    @Value("${app.auth.access-minutes:30}") int minutes) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(configuredKey);
        } catch (IllegalArgumentException invalidEncoding) {
            throw new IllegalArgumentException("AUTH_JWT_KEY must contain a Base64-encoded signing key");
        }
        if (key.length < 32) {
            throw new IllegalArgumentException("AUTH_JWT_KEY must contain at least 32 random bytes encoded as Base64");
        }
        if (minutes < 1 || minutes > 60) {
            throw new IllegalArgumentException("AUTH_ACCESS_MINUTES must be between 1 and 60");
        }

        var secret = new SecretKeySpec(key, "HmacSHA256");
        this.encoder = NimbusJwtEncoder.withSecretKey(secret).algorithm(MacAlgorithm.HS256).build();
        this.decoder = NimbusJwtDecoder.withSecretKey(secret).macAlgorithm(MacAlgorithm.HS256).build();
        this.lifetime = Duration.ofMinutes(minutes);
    }

    public Duration lifetime() { return lifetime; }

    public String issue(UUID accountId, AccountRole role) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE))
                .subject(accountId.toString()).id(UUID.randomUUID().toString())
                .issuedAt(now).expiresAt(now.plus(lifetime))
                .claim("token_use", ACCESS).claim("role", role.name()).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public Optional<Token> read(String encoded) {
        if (encoded == null || encoded.isBlank() || encoded.length() > 2048) return Optional.empty();
        try {
            var verified = decoder.decode(encoded);
            Instant now = Instant.now();
            Instant expires = verified.getExpiresAt();
            Instant issued = verified.getIssuedAt();
            if (!ISSUER.equals(verified.getClaimAsString("iss"))
                    || !List.of(AUDIENCE).equals(verified.getAudience())
                    || !ACCESS.equals(verified.getClaimAsString("token_use"))
                    || expires == null || !expires.isAfter(now)
                    || issued == null || issued.isAfter(now.plusSeconds(5))
                    || !expires.isAfter(issued) || expires.isAfter(issued.plus(lifetime))) {
                return Optional.empty();
            }
            return Optional.of(new Token(UUID.fromString(verified.getId()), UUID.fromString(verified.getSubject()),
                    AccountRole.valueOf(verified.getClaimAsString("role")), expires));
        } catch (JwtException | IllegalArgumentException | NullPointerException invalid) {
            return Optional.empty();
        }
    }

    public record Token(UUID id, UUID accountId, AccountRole role, Instant expiresAt) {}
}
