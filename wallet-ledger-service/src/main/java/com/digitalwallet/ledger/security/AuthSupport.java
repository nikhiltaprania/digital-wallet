package com.digitalwallet.ledger.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

/** Small helpers to read identity/roles from the authenticated JWT. */
public final class AuthSupport {

    private AuthSupport() {
    }

    /** The authenticated subject (account owner id). */
    public static UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    /** The human handle (username) from the {@code name} claim; falls back to the subject. */
    public static String name(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return name != null ? name : jwt.getSubject();
    }

    public static boolean isAdmin(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return roles != null && roles.contains("ROLE_ADMIN");
    }
}
