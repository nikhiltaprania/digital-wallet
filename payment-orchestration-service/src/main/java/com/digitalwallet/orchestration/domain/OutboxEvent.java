package com.digitalwallet.orchestration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A transactional-outbox row. Written in the same transaction as the saga state
 * change it describes; a polling publisher relays it to Kafka and marks it PUBLISHED
 * (docs/05 §B). The {@code id} doubles as the event id consumers dedup on.
 */
@Entity
@Table(name = "outbox")
public class OutboxEvent {

    public enum Status { PENDING, PUBLISHED }

    @Id
    private UUID id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "event_version", nullable = false)
    private int eventVersion;

    @Column(name = "payload", nullable = false)
    private String payload;

    @Column(name = "headers", nullable = false)
    private String headers;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEvent() {
        // for JPA
    }

    public static OutboxEvent pending(UUID aggregateId, String eventType, int eventVersion,
                                      String payload, String headers) {
        OutboxEvent e = new OutboxEvent();
        e.id = UUID.randomUUID();
        e.aggregateId = aggregateId;
        e.eventType = eventType;
        e.eventVersion = eventVersion;
        e.payload = payload;
        e.headers = headers;
        e.status = Status.PENDING;
        e.createdAt = Instant.now();
        return e;
    }

    public void markPublished() {
        this.status = Status.PUBLISHED;
        this.publishedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public int getEventVersion() {
        return eventVersion;
    }

    public String getPayload() {
        return payload;
    }

    public String getHeaders() {
        return headers;
    }

    public Status getStatus() {
        return status;
    }
}
