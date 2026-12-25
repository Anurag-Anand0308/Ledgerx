package com.ledgerx.notification.outbox;

import com.ledgerx.notification.dto.FinancialEventPayload;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Writes domain events into outbox_events inside the CALLER's active DB transaction.
 * Propagation.MANDATORY ensures an event is NEVER emitted for a rolled-back financial write
 * and NEVER lost on a committed financial write (eliminates dual-write problem, ADR-009).
 */
@Service
public class OutboxEventService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String defaultTopic;

    public OutboxEventService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            Clock clock,
            @Value("${ledgerx.outbox.topic:ledgerx.financial-events}") String defaultTopic
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.defaultTopic = defaultTopic;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueueTransactionEvent(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String notificationType,
            String transactionReference,
            List<FinancialEventPayload.NotificationTarget> targets
    ) {
        UUID eventId = UUID.randomUUID();
        FinancialEventPayload payload = new FinancialEventPayload(
                eventId, eventType, notificationType, transactionReference, targets
        );
        String json = objectMapper.writeValueAsString(payload);
        Instant now = Instant.now(clock);

        jdbcTemplate.update(
                """
                INSERT INTO outbox_events
                    (id, aggregate_type, aggregate_id, event_type, topic, payload, status, retry_count, next_attempt_at, created_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), 'PENDING', 0, ?, ?)
                """,
                eventId, aggregateType, aggregateId, eventType, defaultTopic, json,
                Timestamp.from(now), Timestamp.from(now)
        );
        return eventId;
    }
}
