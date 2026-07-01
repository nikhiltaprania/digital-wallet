package com.digitalwallet.auth;

import com.digitalwallet.auth.web.TokenRequest;
import com.digitalwallet.auth.web.TokenResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;

/** The issuer mints tokens that validate against its own published JWKS. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthServerIT {

    @Autowired
    private TestRestTemplate rest;

    @LocalServerPort
    private int port;

    @Test
    void issuesUserTokenThatValidatesAgainstJwks() {
        ResponseEntity<TokenResponse> response = rest.postForEntity("/auth/token",
                new TokenRequest("password", "alice", "password", null, null), TokenResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = response.getBody().accessToken();
        assertThat(token).isNotBlank();

        Jwt jwt = jwtDecoder().decode(token);
        assertThat(jwt.getSubject()).isEqualTo("11111111-1111-1111-1111-111111111111");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ROLE_USER");
    }

    @Test
    void issuesServiceTokenWithServiceRole() {
        ResponseEntity<TokenResponse> response = rest.postForEntity("/auth/token",
                new TokenRequest("client_credentials", null, null, "orchestration-service", "orchestration-secret"),
                TokenResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Jwt jwt = jwtDecoder().decode(response.getBody().accessToken());
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ROLE_SERVICE");
    }

    @Test
    void rejectsBadCredentials() {
        ResponseEntity<String> response = rest.postForEntity("/auth/token",
                new TokenRequest("password", "alice", "wrong", null, null), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withJwkSetUri("http://localhost:" + port + "/.well-known/jwks.json").build();
    }
}
