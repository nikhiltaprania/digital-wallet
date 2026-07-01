package com.digitalwallet.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Minimal local JWT issuer (CLAUDE.md §4.7, ADR-0009). Signs RS256 access tokens for a
 * few demo users and for service-to-service clients, and publishes a JWKS so every
 * resource server can validate them. This is deliberately NOT a full IdP — just enough
 * to demonstrate real token issuance + validation on free, local infrastructure.
 */
@SpringBootApplication
public class AuthServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(AuthServerApplication.class, args);
    }
}
