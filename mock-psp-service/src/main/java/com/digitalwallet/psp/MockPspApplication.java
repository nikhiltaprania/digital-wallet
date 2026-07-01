package com.digitalwallet.psp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Mock PSP — a stub external payment provider (CLAUDE.md §9). It imitates a real
 * provider and is configurable to inject latency, timeouts, declines, and errors on
 * demand, which is what makes the saga-rollback, circuit-breaker, and recovery
 * behaviours demonstrable for real. Deliberately in-memory: it is a test double, not
 * a system of record, so it needs no database (see docs/01 §3.4).
 */
@SpringBootApplication
public class MockPspApplication {

    public static void main(String[] args) {
        SpringApplication.run(MockPspApplication.class, args);
    }
}
