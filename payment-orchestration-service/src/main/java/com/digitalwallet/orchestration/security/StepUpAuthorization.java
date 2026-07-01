package com.digitalwallet.orchestration.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Step-up authorization for money movement (P1, docs/18). Starting a payment requires an
 * {@code X-Txn-Authorization} header carrying a short-lived step-up token the user obtained
 * by entering their transaction PIN at the auth-server.
 *
 * <p>The token is validated with the SAME {@link JwtDecoder} the resource server already
 * trusts (signature + expiry); we additionally require {@code txn_auth} and a subject that
 * matches the paying user. Failures return 403 so the SPA re-prompts for the PIN rather than
 * ending the session.
 */
@Component
public class StepUpAuthorization {

    private final JwtDecoder decoder;

    public StepUpAuthorization(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    public void require(String token, String expectedSubject) {
        if (token == null || token.isBlank()) {
            throw forbidden("Transaction authorization required — enter your PIN to continue.");
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (JwtException e) {
            throw forbidden("Transaction authorization is invalid or expired — enter your PIN again.");
        }
        if (!Boolean.TRUE.equals(jwt.getClaim("txn_auth"))) {
            throw forbidden("A PIN confirmation is required for this action.");
        }
        if (!expectedSubject.equals(jwt.getSubject())) {
            throw forbidden("Transaction authorization does not match the signed-in user.");
        }
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }
}
