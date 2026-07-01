package com.digitalwallet.psp;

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

/** Test-only JWT decoder + minter so PSP tests can present SERVICE / ADMIN tokens. */
@TestConfiguration
public class TestSecurity {

    private static final RSAKey RSA = generate();

    @Bean
    public JwtDecoder testJwtDecoder() throws Exception {
        return NimbusJwtDecoder.withPublicKey(RSA.toRSAPublicKey()).build();
    }

    public static String serviceToken() {
        return mint("orchestration-service", List.of("ROLE_SERVICE"));
    }

    public static String adminToken() {
        return mint(UUID.randomUUID().toString(), List.of("ROLE_ADMIN"));
    }

    private static String mint(String subject, List<String> roles) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(subject)
                    .issuer("test")
                    .issueTime(new Date())
                    .expirationTime(new Date(System.currentTimeMillis() + 3_600_000))
                    .claim("roles", roles)
                    .build();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(RSA.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(RSA.toRSAPrivateKey()));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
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
