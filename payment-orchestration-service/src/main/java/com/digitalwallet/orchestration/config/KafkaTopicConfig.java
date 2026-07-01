package com.digitalwallet.orchestration.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Declares the payment-events topic so it exists wherever a broker is reachable. */
@Configuration
public class KafkaTopicConfig {

    @Bean
    public NewTopic paymentEventsTopic(@Value("${app.kafka.payment-events-topic:payment-events}") String topic) {
        return TopicBuilder.name(topic).partitions(1).replicas(1).build();
    }
}
