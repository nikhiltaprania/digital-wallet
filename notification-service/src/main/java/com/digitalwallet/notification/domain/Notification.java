package com.digitalwallet.notification.domain;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.UUID;

/**
 * A user notification, stored in MongoDB. The {@code message} content varies by type and
 * the document is append-only history — exactly the document-oriented, schema-flexible
 * workload Mongo fits (docs/02). Delivery state ({@code status}/{@code attempts}) is
 * tracked here and advanced by the (mock) delivery + retry mechanics.
 */
@Document("notifications")
public class Notification {

    @Id
    private String id;

    @Indexed
    private String eventId;

    @Indexed
    private String userId;

    private NotificationType type;
    private Channel channel;
    private String title;
    private String message;

    @Indexed
    private NotificationStatus status;

    private int attempts;
    private String lastError;
    /** Read state (R2) — separate from delivery {@code status}; defaults false for old docs. */
    private boolean read;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant sentAt;

    public Notification() {
    }

    public static Notification create(String eventId, String userId, NotificationType type,
                                      String title, String message) {
        Notification n = new Notification();
        n.id = UUID.randomUUID().toString();
        n.eventId = eventId;
        n.userId = userId;
        n.type = type;
        n.channel = Channel.EMAIL;
        n.title = title;
        n.message = message;
        n.status = NotificationStatus.PENDING;
        n.attempts = 0;
        Instant now = Instant.now();
        n.createdAt = now;
        n.updatedAt = now;
        return n;
    }

    public void markSent() {
        this.attempts++;
        this.status = NotificationStatus.SENT;
        this.lastError = null;
        Instant now = Instant.now();
        this.sentAt = now;
        this.updatedAt = now;
    }

    public void markFailed(String error) {
        this.attempts++;
        this.status = NotificationStatus.FAILED;
        this.lastError = error;
        this.updatedAt = Instant.now();
    }

    public void markRead() {
        this.read = true;
        this.updatedAt = Instant.now();
    }

    public boolean isRead() {
        return read;
    }

    public String getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getUserId() {
        return userId;
    }

    public NotificationType getType() {
        return type;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getTitle() {
        return title;
    }

    public String getMessage() {
        return message;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
