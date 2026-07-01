package com.digitalwallet.reconciliation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Reconciliation &amp; Settlement service — an independent financial control. On a
 * schedule (and on demand), it re-derives the platform's books from three independent
 * sources — the wallet-ledger, the orchestration sagas, and the Mock PSP — cross-checks
 * them, and records any anomaly as a tri+ able discrepancy (docs/01 §5, the deferred
 * Reconciliation service, now built).
 */
@EnableScheduling
@SpringBootApplication
public class ReconciliationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReconciliationServiceApplication.class, args);
    }
}
