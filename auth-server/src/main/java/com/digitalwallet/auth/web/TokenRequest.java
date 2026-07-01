package com.digitalwallet.auth.web;

/**
 * Token request. {@code grantType=password} uses username/password (a wallet owner);
 * {@code grantType=client_credentials} uses clientId/clientSecret (a service).
 */
public record TokenRequest(
        String grantType,
        String username,
        String password,
        String clientId,
        String clientSecret
) {
}
