package com.digitalwallet.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Mints RS256 access tokens. The {@code roles} claim carries authorities (e.g.
 * ROLE_USER, ROLE_SERVICE, ROLE_ADMIN); {@code sub} is the stable user/service id that
 * resource servers use for ownership checks.
 */
@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final String issuer;
    private final Duration ttl;
    private final Duration stepUpTtl;

    public TokenService(JwtEncoder encoder,
                        @Value("${auth.issuer:http://localhost:9000}") String issuer,
                        @Value("${auth.token-ttl-seconds:3600}") long ttlSeconds,
                        @Value("${auth.step-up-ttl-seconds:120}") long stepUpTtlSeconds) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.ttl = Duration.ofSeconds(ttlSeconds);
        this.stepUpTtl = Duration.ofSeconds(stepUpTtlSeconds);
    }

    public Token mint(String subject, String name, List<String> roles, String tokenUse) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .subject(subject)
                // The human handle (username / client id). Downstream services use it to
                // attribute actions and show "who" without calling back to auth (docs/17).
                .claim("name", name)
                .audience(List.of("digital-wallet"))
                .claim("roles", roles)
                .claim("scope", String.join(" ", roles))
                .claim("token_use", tokenUse)
                .build();
        String value = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(() -> "RS256").build(), claims))
                .getTokenValue();
        return new Token(value, ttl.toSeconds());
    }

    /**
     * Mints a short-lived <em>step-up</em> token (P1, docs/18) proving the user just entered
     * their transaction PIN. It carries {@code txn_auth=true} and a short TTL; the money
     * services validate it (via the same JWKS) on the transfer/payment/close request. It
     * grants no roles — it is proof of a fresh PIN, not a session.
     */
    public Token mintStepUp(String subject, String name) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(now)
                .expiresAt(now.plus(stepUpTtl))
                .subject(subject)
                .claim("name", name)
                .audience(List.of("digital-wallet"))
                .claim("token_use", "txn")
                .claim("txn_auth", true)
                .build();
        String value = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(() -> "RS256").build(), claims))
                .getTokenValue();
        return new Token(value, stepUpTtl.toSeconds());
    }

    public record Token(String accessToken, long expiresInSeconds) {
    }
}
