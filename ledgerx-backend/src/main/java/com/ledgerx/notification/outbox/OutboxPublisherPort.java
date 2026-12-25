package com.ledgerx.notification.outbox;

/**
 * Port for publishing serialized outbox events to the message broker (Apache Kafka).
 */
public interface OutboxPublisherPort {
    void publish(String topic, String eventKey, String payloadJson);
}
