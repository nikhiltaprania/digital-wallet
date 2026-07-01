package com.digitalwallet.ledger.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base for money-path integration tests. Runs against a REAL PostgreSQL 16 via
 * Testcontainers (no mocking the database for money tests — CLAUDE.md §0.7).
 * Flyway applies the real migrations to the container, so the schema, constraints,
 * and the append-only trigger under test are exactly those used in production.
 *
 * <p>Uses the Testcontainers singleton pattern: one container shared across all
 * test classes (started once, reused), kept fast and cleaned up by Ryuk.
 */
public abstract class AbstractPostgresIT {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // No Kafka in tests: the best-effort AccountCreated publish fails fast instead
        // of blocking on metadata for the default max.block.ms.
        registry.add("spring.kafka.bootstrap-servers", () -> "localhost:59999");
        registry.add("spring.kafka.producer.properties.max.block.ms", () -> "500");
    }
}
