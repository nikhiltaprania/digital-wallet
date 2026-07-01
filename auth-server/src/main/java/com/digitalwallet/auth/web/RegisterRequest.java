package com.digitalwallet.auth.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Self-registration request (R1). Yields a ROLE_USER account. */
public record RegisterRequest(
        @NotBlank
        @Size(min = 3, max = 32)
        @Pattern(regexp = "^[a-zA-Z0-9_.-]+$", message = "username may use letters, digits, and . _ -")
        String username,

        @NotBlank
        @Size(min = 6, max = 72, message = "password must be 6–72 characters")
        String password
) {
}
