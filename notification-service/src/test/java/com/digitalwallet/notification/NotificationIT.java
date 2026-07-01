package com.digitalwallet.notification;

import com.digitalwallet.notification.domain.Notification;
import com.digitalwallet.notification.domain.NotificationStatus;
import com.digitalwallet.notification.domain.NotificationType;
import com.digitalwallet.notification.repository.NotificationRepository;
import com.digitalwallet.notification.service.MockDeliveryChannel;
import com.digitalwallet.notification.service.NotificationService;
import com.digitalwallet.notification.support.AbstractIT;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The notification service consumes a business event into a SENT notification, dedups a
 * redelivery, and retries a delivery that initially fails — all against real Mongo + Kafka.
 */
@SpringBootTest
class NotificationIT extends AbstractIT {

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private NotificationRepository notifications;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private MockDeliveryChannel channel;

    @BeforeEach
    void reset() {
        channel.setForceFailure(false);
        notifications.deleteAll();
    }

    @Test
    void accountCreatedBecomesSentNotificationAndDedupsRedelivery() {
        String owner = UUID.randomUUID().toString();
        String eventId = UUID.randomUUID().toString();
        String payload = "{\"accountId\":\"%s\",\"ownerId\":\"%s\",\"currency\":\"USD\"}"
                .formatted(UUID.randomUUID(), owner);

        publish("account-events", eventId, "AccountCreated", payload);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            List<Notification> found = notifications.findByUserIdOrderByCreatedAtDesc(owner);
            assertThat(found).hasSize(1);
            assertThat(found.get(0).getType()).isEqualTo(NotificationType.ACCOUNT_CREATED);
            assertThat(found.get(0).getStatus()).isEqualTo(NotificationStatus.SENT);
        });

        // Redelivery of the same event id must not create a second notification.
        publish("account-events", eventId, "AccountCreated", payload);
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(8)).untilAsserted(() ->
                assertThat(notifications.findByUserIdOrderByCreatedAtDesc(owner)).hasSize(1));
    }

    @Test
    void failedDeliveryIsRetriedToSent() {
        channel.setForceFailure(true);
        String owner = UUID.randomUUID().toString();
        String payload = "{\"sagaId\":\"%s\",\"ownerId\":\"%s\",\"amount\":5000,\"currency\":\"USD\",\"state\":\"COMPLETED\"}"
                .formatted(UUID.randomUUID(), owner);

        publish("payment-events", UUID.randomUUID().toString(), "PaymentCompleted", payload);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            List<Notification> found = notifications.findByUserIdOrderByCreatedAtDesc(owner);
            assertThat(found).hasSize(1);
            assertThat(found.get(0).getStatus()).isEqualTo(NotificationStatus.FAILED);
        });

        // Clear the fault and let the retry sweep deliver it.
        channel.setForceFailure(false);
        notificationService.retryFailed();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(notifications.findByUserIdOrderByCreatedAtDesc(owner).get(0).getStatus())
                        .isEqualTo(NotificationStatus.SENT));
    }

    private void publish(String topic, String eventId, String eventType, String payload) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, eventId, payload);
        record.headers().add("eventId", eventId.getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", eventType.getBytes(StandardCharsets.UTF_8));
        kafka.send(record);
    }
}
