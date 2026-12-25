package com.ledgerx.notification.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Polls pending outbox events with FOR UPDATE SKIP LOCKED (multi-instance safe)
 * and publishes them with at-least-once semantics and exponential backoff retry.
 */
@Service
public class OutboxRelayService {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final OutboxPublisherPort publisher;
    private final Clock clock;
    private final int batchSize;
    private final int maxRetries;

    public OutboxRelayService(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            OutboxPublisherPort publisher,
            Clock clock,
            @Value("${ledgerx.outbox.batch-size:50}") int batchSize,
            @Value("${ledgerx.outbox.max-retries:5}") int maxRetries
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.publisher = publisher;
        this.clock = clock;
        this.batchSize = batchSize;
        this.maxRetries = maxRetries;
    }

    public int relayPendingBatch() {
        Integer count = transactionTemplate.execute(status -> {
            Instant now = Instant.now(clock);
            List<Map<String, Object>> pending = jdbcTemplate.queryForList(
                    """
                    SELECT id, topic, payload::text AS payload, retry_count
                    FROM outbox_events
                    WHERE status = 'PENDING' AND next_attempt_at <= ?
                    ORDER BY created_at ASC
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                    """,
                    Timestamp.from(now), batchSize
            );

            int published = 0;
            for (Map<String, Object> row : pending) {
                UUID eventId = (UUID) row.get("id");
                String topic = (String) row.get("topic");
                String payload = (String) row.get("payload");
                int retryCount = ((Number) row.get("retry_count")).intValue();

                try {
                    publisher.publish(topic, eventId.toString(), payload);
                    jdbcTemplate.update(
                            "UPDATE outbox_events SET status = 'PUBLISHED', published_at = ? WHERE id = ?",
                            Timestamp.from(Instant.now(clock)), eventId
                    );
                    published++;
                } catch (RuntimeException ex) {
                    int nextRetry = retryCount + 1;
                    if (nextRetry >= maxRetries) {
                        log.error("Outbox event {} exhausted {} retries; marking FAILED", eventId, maxRetries);
                        jdbcTemplate.update(
                                "UPDATE outbox_events SET status = 'FAILED', retry_count = ? WHERE id = ?",
                                nextRetry, eventId
                        );
                    } else {
                        long backoffSeconds = 5L * (1L << Math.min(retryCount, 6));
                        Instant nextAttempt = Instant.now(clock).plus(Duration.ofSeconds(backoffSeconds));
                        log.warn("Outbox publish failed for {} (attempt {}/{}), retrying at {}",
                                eventId, nextRetry, maxRetries, nextAttempt);
                        jdbcTemplate.update(
                                "UPDATE outbox_events SET retry_count = ?, next_attempt_at = ? WHERE id = ?",
                                nextRetry, Timestamp.from(nextAttempt), eventId
                        );
                    }
                }
            }
            return published;
        });
        return count == null ? 0 : count;
    }
}
