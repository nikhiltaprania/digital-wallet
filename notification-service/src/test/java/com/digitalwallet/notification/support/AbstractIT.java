package com.digitalwallet.notification.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.redpanda.RedpandaContainer;

/** Base for notification tests — real MongoDB + Kafka (Redpanda) via singleton containers. */
public abstract class AbstractIT {

    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7");
    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    static {
        MONGO.start();
        REDPANDA.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
        registry.add("spring.kafka.bootstrap-servers",
                () -> REDPANDA.getBootstrapServers().replace("PLAINTEXT://", ""));
        // The service is consumer-only in prod; tests need a producer to publish events.
        registry.add("spring.kafka.producer.key-serializer",
                () -> "org.apache.kafka.common.serialization.StringSerializer");
        registry.add("spring.kafka.producer.value-serializer",
                () -> "org.apache.kafka.common.serialization.StringSerializer");
    }
}
