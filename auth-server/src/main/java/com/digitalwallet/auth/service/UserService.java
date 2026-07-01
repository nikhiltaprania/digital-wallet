package com.digitalwallet.auth.service;

import com.digitalwallet.auth.domain.AppUser;
import com.digitalwallet.auth.repository.AppUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Registration + credential verification against the persisted store (R1). Self-registration
 * always yields {@code ROLE_USER}; elevated roles are seeded ({@link #ensureUser}), never
 * self-granted. A duplicate username is caught by the unique constraint (race-safe).
 */
@Service
public class UserService {

    private final AppUserRepository users;
    private final PasswordEncoder encoder;

    public UserService(AppUserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    /** Verify a username/password (constant-effort BCrypt compare). */
    public Optional<AppUser> authenticate(String username, String rawPassword) {
        return users.findByUsername(username)
                .filter(u -> encoder.matches(rawPassword, u.getPasswordHash()));
    }

    /** Register a new wallet owner (ROLE_USER). Throws on a duplicate username via the unique index. */
    @Transactional
    public AppUser register(String username, String rawPassword) {
        AppUser user = new AppUser(UUID.randomUUID(), username, encoder.encode(rawPassword), "ROLE_USER");
        return users.save(user);
    }

    /** Idempotent seed for demo identities with a STABLE id (so ledger ownership stays intact). */
    @Transactional
    public void ensureUser(UUID id, String username, String rawPassword, String roles) {
        ensureUser(id, username, rawPassword, roles, null);
    }

    /**
     * Idempotent seed with an optional demo transaction PIN. Seeding a known PIN lets the demo
     * "just work" (transfer/pay prompt is pre-satisfiable); self-registered users set their own.
     */
    @Transactional
    public void ensureUser(UUID id, String username, String rawPassword, String roles, String rawPin) {
        if (users.findByUsername(username).isEmpty()) {
            AppUser user = new AppUser(id, username, encoder.encode(rawPassword), roles);
            if (rawPin != null) {
                user.setPinHash(encoder.encode(rawPin));
            }
            users.save(user);
        }
    }

    // --- Transaction PIN (P1, docs/18). The PIN is a SECOND factor for money movement,
    // stored only as a BCrypt hash and verified server-side. ---

    /** Whether the user has set a transaction PIN yet (drives the "create your PIN" prompt). */
    public boolean hasPin(UUID userId) {
        return users.findById(userId).map(AppUser::hasPin).orElse(false);
    }

    /** Set or change the transaction PIN. The caller's identity is the authenticated subject. */
    @Transactional
    public void setPin(UUID userId, String rawPin) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown user"));
        user.setPinHash(encoder.encode(rawPin));
        users.save(user);
    }

    /** Constant-effort BCrypt compare of a candidate PIN against the stored hash. */
    public boolean verifyPin(UUID userId, String rawPin) {
        return users.findById(userId)
                .filter(AppUser::hasPin)
                .map(u -> encoder.matches(rawPin, u.getPinHash()))
                .orElse(false);
    }
}
