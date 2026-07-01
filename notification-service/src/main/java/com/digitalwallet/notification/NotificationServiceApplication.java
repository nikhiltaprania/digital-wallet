package com.digitalwallet.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Notification service — a purely event-driven consumer of business events. It turns
 * PaymentCompleted/Failed, ReconciliationCompleted, and AccountCreated events into user
 * notifications, tracks delivery status, retries failures, and keeps a queryable history
 * (docs/01 §5). History is the append-only, schema-flexible document workload MongoDB is
 * for (docs/02, ADR-0012) — its first real consumer.
 */
@EnableScheduling
@SpringBootApplication
public class NotificationServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationServiceApplication.class, args);
    }
}
