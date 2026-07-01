package com.digitalwallet.notification.service;

import com.digitalwallet.notification.domain.Notification;
import com.digitalwallet.notification.domain.NotificationStatus;
import com.digitalwallet.notification.domain.NotificationType;
import com.digitalwallet.notification.repository.NotificationRepository;
import com.digitalwallet.notification.web.NotificationStream;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Turns business events into notifications and manages their delivery lifecycle:
 * idempotent consumption → generation (PENDING) → delivery (SENT/FAILED) → bounded retry.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final String OPERATIONS = "operations";

    private final NotificationRepository notifications;
    private final ProcessedEventStore processed;
    private final DeliveryChannel channel;
    private final ObjectMapper objectMapper;
    private final MeterRegistry metrics;
    private final NotificationStream stream;
    private final int maxAttempts;

    public NotificationService(NotificationRepository notifications, ProcessedEventStore processed,
                               DeliveryChannel channel, ObjectMapper objectMapper, MeterRegistry metrics,
                               NotificationStream stream,
                               @Value("${app.notifications.max-attempts:3}") int maxAttempts) {
        this.notifications = notifications;
        this.processed = processed;
        this.channel = channel;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.stream = stream;
        this.maxAttempts = maxAttempts;
    }

    /** Idempotently handle one business event: dedup, generate, deliver. */
    public void handle(String eventId, String eventType, String payloadJson) {
        if (!processed.markProcessed(eventId)) {
            log.info("Duplicate event {} ignored", eventId);
            return;
        }
        Notification notification = generate(eventId, eventType, payloadJson);
        if (notification == null) {
            log.info("No notification generated for event type {}", eventType);
            return;
        }
        notifications.save(notification);
        metrics.counter("notifications_generated_total", "type", notification.getType().name()).increment();
        attemptDelivery(notification);
        // Push to any open SSE streams for this user so the UI updates in real time (R2).
        stream.publish(notification.getUserId(), notification);
    }

    private Notification generate(String eventId, String eventType, String payloadJson) {
        JsonNode p;
        try {
            p = objectMapper.readTree(payloadJson);
        } catch (Exception e) {
            log.warn("Unparseable payload for event {} ({}): {}", eventId, eventType, e.toString());
            return null;
        }
        return switch (eventType == null ? "" : eventType) {
            case "AccountCreated" -> Notification.create(eventId, text(p, "ownerId"),
                    NotificationType.ACCOUNT_CREATED, "Wallet created",
                    "Your " + text(p, "currency") + " wallet " + text(p, "accountId") + " is ready.");
            case "TransferSent" -> Notification.create(eventId, text(p, "userId"),
                    NotificationType.TRANSFER_SENT, "Money sent",
                    "You sent " + money(p) + " to " + text(p, "otherName") + refSuffix(p));
            case "TransferReceived" -> Notification.create(eventId, text(p, "userId"),
                    NotificationType.TRANSFER_RECEIVED, "Money received",
                    "You received " + money(p) + " from " + text(p, "otherName") + refSuffix(p));
            case "PaymentCompleted" -> Notification.create(eventId, text(p, "ownerId"),
                    NotificationType.PAYMENT_COMPLETED, "Payment completed",
                    "Your payment of " + money(p) + payee(p) + " completed.");
            case "PaymentFailed" -> Notification.create(eventId, text(p, "ownerId"),
                    NotificationType.PAYMENT_FAILED, "Payment failed",
                    "Your payment of " + money(p) + payee(p)
                            + " could not be completed (" + text(p, "failureReason") + ").");
            case "MerchantPaymentReceived" -> Notification.create(eventId, text(p, "userId"),
                    NotificationType.MERCHANT_PAYMENT_RECEIVED, "Payment received",
                    "You received a payment of " + money(p) + refSuffix(p));
            case "ReconciliationCompleted" -> Notification.create(eventId, OPERATIONS,
                    NotificationType.RECONCILIATION_ALERT, "Reconciliation completed",
                    "Run " + text(p, "runId") + ": " + p.path("discrepancyCount").asInt()
                            + " discrepancies (" + p.path("criticalCount").asInt() + " critical).");
            default -> null;
        };
    }

    private void attemptDelivery(Notification notification) {
        boolean delivered = channel.deliver(notification);
        if (delivered) {
            notification.markSent();
            metrics.counter("notifications_delivered_total", "status", "SENT").increment();
        } else {
            notification.markFailed("delivery channel reported failure");
            metrics.counter("notifications_delivered_total", "status", "FAILED").increment();
        }
        notifications.save(notification);
    }

    /** Re-attempt FAILED notifications still within the retry budget. */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${app.notifications.retry-interval-ms:15000}")
    public void retryFailed() {
        List<Notification> toRetry = notifications.findByStatusAndAttemptsLessThan(
                NotificationStatus.FAILED, maxAttempts);
        for (Notification n : toRetry) {
            log.info("Retrying notification {} (attempt {})", n.getId(), n.getAttempts() + 1);
            attemptDelivery(n);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }

    /** Format minor units as major-unit money, e.g. 15000 INR -> "150.00 INR". */
    private static String money(JsonNode p) {
        return String.format("%.2f", p.path("amount").asLong() / 100.0) + " " + text(p, "currency");
    }

    private static String refSuffix(JsonNode p) {
        String ref = text(p, "reference");
        return (ref == null || ref.isBlank()) ? "" : " — " + ref;
    }

    /** " to <merchant>" when the payment carries a merchant name. */
    private static String payee(JsonNode p) {
        String m = text(p, "merchantName");
        return (m == null || m.isBlank()) ? "" : " to " + m;
    }
}
