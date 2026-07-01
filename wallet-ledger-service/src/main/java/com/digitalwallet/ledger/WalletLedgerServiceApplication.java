package com.digitalwallet.ledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Wallet / Ledger service — the heart of the platform.
 *
 * <p>Owns accounts and the immutable double-entry ledger in PostgreSQL. Phase 1
 * is an empty skeleton: datasource, Flyway baseline, and health/readiness only.
 * The ledger schema, invariants, and transfer logic arrive in Phases 2–3
 * (see docs/03-ledger-design.md).
 */
@SpringBootApplication
public class WalletLedgerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(WalletLedgerServiceApplication.class, args);
    }
}
