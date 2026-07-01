package com.digitalwallet.notification.service;

import com.digitalwallet.notification.domain.ProcessedEvent;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Idempotent-consumer dedup on MongoDB. {@code insert} (not save) fails with a duplicate
 * key if the event id was already recorded, so a redelivered event is handled at most once.
 */
@Component
public class ProcessedEventStore {

    private final MongoTemplate mongo;

    public ProcessedEventStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** @return true if newly recorded (process it); false if already seen (skip). */
    public boolean markProcessed(String eventId) {
        try {
            mongo.insert(new ProcessedEvent(eventId));
            return true;
        } catch (DuplicateKeyException alreadyProcessed) {
            return false;
        }
    }
}
