package com.digitalwallet.orchestration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Payment Orchestration service — the saga coordinator for cross-service money
 * flows (docs/06-saga-state-machine.md).
 *
 * <p>Owns durable saga state + the transactional outbox in its own PostgreSQL.
 * Scheduling drives the outbox publisher and the saga recovery sweep.
 */
@EnableScheduling
@SpringBootApplication
public class PaymentOrchestrationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentOrchestrationServiceApplication.class, args);
    }
}
