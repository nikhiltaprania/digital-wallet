package com.digitalwallet.auth.web;

public record TokenResponse(String accessToken, String tokenType, long expiresIn, String subject) {
}
