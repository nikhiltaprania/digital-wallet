package com.digitalwallet.orchestration.consumer;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Consumer-side dedup (docs/05 §B). Records that an event id was handled by a given
 * consumer so a redelivered event is applied at most once (effectively-once on top of
 * Kafka's at-least-once). Plain SQL for exact unique-violation semantics.
 */
@Component
public class ProcessedEventStore {

    private final JdbcTemplate jdbc;

    public ProcessedEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if this event was newly recorded (process it); false if already seen (skip). */
    public boolean markProcessed(UUID eventId, String consumer) {
        try {
            jdbc.update("INSERT INTO processed_event (event_id, consumer) VALUES (?, ?)", eventId, consumer);
            return true;
        } catch (DuplicateKeyException alreadyProcessed) {
            return false;
        }
    }

    public long countFor(UUID eventId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM processed_event WHERE event_id = ?", Long.class, eventId);
        return count == null ? 0 : count;
    }
}
