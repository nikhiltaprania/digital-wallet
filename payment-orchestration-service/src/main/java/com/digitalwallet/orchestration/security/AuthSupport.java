package com.digitalwallet.orchestration.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** Reads the authenticated subject (the paying user) from the JWT. */
public final class AuthSupport {

    private AuthSupport() {
    }

    public static UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
