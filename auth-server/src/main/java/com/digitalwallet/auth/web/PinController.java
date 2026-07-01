package com.digitalwallet.auth.web;

import com.digitalwallet.auth.service.TokenService;
import com.digitalwallet.auth.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Transaction-PIN endpoints (P1, docs/18). The PIN is a SECOND factor for money movement,
 * separate from the login password. All three endpoints identify the user from their
 * authenticated session JWT — never from the request body.
 *
 * <ul>
 *   <li>{@code GET  /auth/pin/status} — has the user set a PIN yet?</li>
 *   <li>{@code POST /auth/pin}        — set or change the PIN (BCrypt-hashed server-side).</li>
 *   <li>{@code POST /auth/verify-pin} — verify the PIN and mint a short-lived step-up token.</li>
 * </ul>
 */
@RestController
public class PinController {

    private final UserService users;
    private final TokenService tokens;

    public PinController(UserService users, TokenService tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    @GetMapping("/auth/pin/status")
    public PinStatusResponse status(@AuthenticationPrincipal Jwt jwt) {
        return new PinStatusResponse(users.hasPin(subject(jwt)));
    }

    @PostMapping("/auth/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPin(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SetPinRequest request) {
        users.setPin(subject(jwt), request.pin());
    }

    @PostMapping("/auth/verify-pin")
    public TokenResponse verifyPin(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VerifyPinRequest request) {
        UUID userId = subject(jwt);
        if (!users.verifyPin(userId, request.pin())) {
            // 422 (not 401) so the SPA shows "incorrect PIN" inline rather than ending the session.
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Incorrect PIN");
        }
        TokenService.Token token = tokens.mintStepUp(userId.toString(), name(jwt));
        return new TokenResponse(token.accessToken(), "Bearer", token.expiresInSeconds(), userId.toString());
    }

    private static UUID subject(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private static String name(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return name != null ? name : jwt.getSubject();
    }
}
