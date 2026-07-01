package com.digitalwallet.notification.consumer;

import com.digitalwallet.notification.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Consumes business events from the platform's topics and hands them to the notification
 * service. Idempotent (dedup happens downstream); an event without an {@code eventId} is
 * dropped rather than blocking the partition.
 */
@Component
public class BusinessEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(BusinessEventConsumer.class);

    private final NotificationService notifications;

    public BusinessEventConsumer(NotificationService notifications) {
        this.notifications = notifications;
    }

    @KafkaListener(
            topics = {"${app.kafka.payment-events-topic:payment-events}",
                    "${app.kafka.reconciliation-events-topic:reconciliation-events}",
                    "${app.kafka.account-events-topic:account-events}",
                    "${app.kafka.transfer-events-topic:transfer-events}"},
            groupId = "${app.kafka.consumer-group:notification-service}")
    public void onEvent(ConsumerRecord<String, String> record) {
        String eventId = header(record, "eventId");
        String eventType = header(record, "eventType");
        if (eventId == null) {
            log.warn("Dropping event with no eventId on topic {}", record.topic());
            return;
        }
        notifications.handle(eventId, eventType, record.value());
    }

    private static String header(ConsumerRecord<String, String> record, String key) {
        Header header = record.headers().lastHeader(key);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
