package com.digitalwallet.auth.service;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Seeds the demo identities on startup (idempotent) so the platform has a working admin and
 * two sample users out of the box. The fixed subjects match the ids the ledger has always
 * used for these owners, so existing wallets stay attached. New users self-register normally.
 *
 * <p>ROLE_ADMIN is seeded here — it is never granted at self-registration (docs/16 §A3).
 */
@Component
public class UserSeeder implements CommandLineRunner {

    private final UserService users;

    public UserSeeder(UserService users) {
        this.users = users;
    }

    /** Demo transaction PIN (P1, docs/18) so the seeded users can move money out of the box. */
    private static final String DEMO_PIN = "123456";

    @Override
    public void run(String... args) {
        users.ensureUser(UUID.fromString("11111111-1111-1111-1111-111111111111"), "alice", "password", "ROLE_USER", DEMO_PIN);
        users.ensureUser(UUID.fromString("22222222-2222-2222-2222-222222222222"), "bob", "password", "ROLE_USER", DEMO_PIN);
        users.ensureUser(UUID.fromString("33333333-3333-3333-3333-333333333333"), "admin", "password", "ROLE_ADMIN,ROLE_USER", DEMO_PIN);
    }
}
