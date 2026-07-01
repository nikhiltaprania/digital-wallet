package com.digitalwallet.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A registered human user (R1). The {@code id} is the stable {@code sub} that resource
 * servers use for ownership checks. Passwords are stored only as a BCrypt hash. Roles are a
 * comma-separated list (e.g. {@code ROLE_USER} or {@code ROLE_ADMIN,ROLE_USER}) — elevated
 * roles are provisioned, never self-granted at registration.
 */
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /** BCrypt hash of the 6-digit transaction PIN, or null until the user sets one (P1, docs/18). */
    @Column(name = "pin_hash")
    private String pinHash;

    @Column(nullable = false)
    private String roles;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected AppUser() {
    }

    public AppUser(UUID id, String username, String passwordHash, String roles) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
        this.roles = roles;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getPinHash() {
        return pinHash;
    }

    public void setPinHash(String pinHash) {
        this.pinHash = pinHash;
    }

    public boolean hasPin() {
        return pinHash != null && !pinHash.isBlank();
    }

    public List<String> getRoleList() {
        return List.of(roles.split(","));
    }
}
