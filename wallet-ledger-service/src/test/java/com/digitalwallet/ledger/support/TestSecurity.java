package com.digitalwallet.ledger.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.KeyPairGenerator;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Test-only security: a {@link JwtDecoder} backed by a throwaway RSA key (overrides the
 * real jwk-set-uri decoder), plus a minter that signs tokens with the matching private
 * key. Lets HTTP tests present real, validatable JWTs without standing up the auth-server.
 */
@TestConfiguration
public class TestSecurity {

    private static final RSAKey RSA = generate();

    @Bean
    public JwtDecoder testJwtDecoder() throws Exception {
        return NimbusJwtDecoder.withPublicKey(RSA.toRSAPublicKey()).build();
    }

    public static String userToken(UUID subject) {
        return mint(subject.toString(), List.of("ROLE_USER"));
    }

    /** A PIN step-up token (P1, docs/18) for {@code subject}: carries {@code txn_auth=true}. */
    public static String stepUpToken(UUID subject) {
        return mint(subject.toString(), List.of(), true);
    }

    public static String adminToken() {
        return mint(UUID.randomUUID().toString(), List.of("ROLE_ADMIN", "ROLE_USER"));
    }

    public static String serviceToken() {
        return mint("orchestration-service", List.of("ROLE_SERVICE"));
    }

    private static String mint(String subject, List<String> roles) {
        return mint(subject, roles, false);
    }

    private static String mint(String subject, List<String> roles, boolean stepUp) {
        try {
            JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                    .subject(subject)
                    .issuer("test")
                    .audience("digital-wallet")
                    .issueTime(new Date())
                    .expirationTime(new Date(System.currentTimeMillis() + 3_600_000))
                    .claim("roles", roles);
            if (stepUp) {
                builder.claim("txn_auth", true).claim("token_use", "txn");
            }
            JWTClaimsSet claims = builder.build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(RSA.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(RSA.toRSAPrivateKey()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to mint test token", e);
        }
    }

    private static RSAKey generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            var pair = generator.generateKeyPair();
            return new RSAKey.Builder((java.security.interfaces.RSAPublicKey) pair.getPublic())
                    .privateKey(pair.getPrivate())
                    .keyID("test-key")
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
