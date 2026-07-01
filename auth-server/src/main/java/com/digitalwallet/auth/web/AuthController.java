package com.digitalwallet.auth.web;

import com.digitalwallet.auth.service.DemoIdentities;
import com.digitalwallet.auth.service.TokenService;
import com.digitalwallet.auth.service.UserService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Issues access tokens and registers users.
 * <ul>
 *   <li>{@code POST /auth/register} — create a wallet owner (ROLE_USER) and return a token.</li>
 *   <li>{@code POST /auth/token} — password grant (registered user) or client-credentials (service).</li>
 * </ul>
 * User credentials are checked against the persisted, BCrypt-hashed store (R1); service
 * clients remain in-memory machine identities.
 */
@RestController
public class AuthController {

    private final UserService users;
    private final DemoIdentities clients;
    private final TokenService tokenService;

    public AuthController(UserService users, DemoIdentities clients, TokenService tokenService) {
        this.users = users;
        this.clients = clients;
        this.tokenService = tokenService;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public TokenResponse register(@Valid @RequestBody RegisterRequest request) {
        try {
            var user = users.register(request.username().trim(), request.password());
            return respond(tokenService.mint(user.getId().toString(), user.getUsername(), user.getRoleList(), "user"), user.getId().toString());
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken");
        }
    }

    @PostMapping("/auth/token")
    public TokenResponse token(@RequestBody TokenRequest request) {
        String grant = request.grantType() == null ? "password" : request.grantType();
        return switch (grant) {
            case "password" -> users.authenticate(request.username(), request.password())
                    .map(u -> respond(tokenService.mint(u.getId().toString(), u.getUsername(), u.getRoleList(), "user"), u.getId().toString()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
            case "client_credentials" -> clients.authenticateClient(request.clientId(), request.clientSecret())
                    .map(c -> respond(tokenService.mint(c.clientId(), c.clientId(), c.roles(), "service"), c.clientId()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid client"));
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported grant_type: " + grant);
        };
    }

    private static TokenResponse respond(TokenService.Token token, String subject) {
        return new TokenResponse(token.accessToken(), "Bearer", token.expiresInSeconds(), subject);
    }
}
