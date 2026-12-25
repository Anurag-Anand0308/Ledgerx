package com.ledgerx.notification.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.notification.dto.FinancialEventPayload;
import com.ledgerx.notification.dto.NotificationDto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {

    private static final String CONSUMER_GROUP = "ledgerx-notifications";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public NotificationService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Idempotent event consumer handler: claims event_id in processed_events inside the
     * SAME transaction as inserting notifications, guaranteeing zero duplicates under
     * Kafka at-least-once delivery.
     */
    @Transactional
    public boolean processIncomingEvent(String rawPayloadJson) {
        FinancialEventPayload event = objectMapper.readValue(rawPayloadJson, FinancialEventPayload.class);
        Instant now = Instant.now(clock);

        int claimed = jdbcTemplate.update(
                """
                INSERT INTO processed_events (event_id, consumer_group, processed_at)
                VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """,
                event.eventId(), CONSUMER_GROUP, Timestamp.from(now)
        );
        if (claimed == 0) {
            return false; // Duplicate delivery safely ignored!
        }

        for (FinancialEventPayload.NotificationTarget target : event.targets()) {
            jdbcTemplate.update(
                    """
                    INSERT INTO notifications (id, user_id, event_id, type, title, message, is_read, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, false, ?)
                    ON CONFLICT (event_id, user_id) DO NOTHING
                    """,
                    UUID.randomUUID(),
                    target.userId(),
                    event.eventId(),
                    event.notificationType(),
                    target.title(),
                    target.message(),
                    Timestamp.from(now)
            );
        }
        return true;
    }

    @Transactional(readOnly = true)
    public List<NotificationDto> listForUser(UUID userId, boolean unreadOnly, int limit) {
        int safeLimit = Math.min(Math.max(1, limit), 100);
        String sql = unreadOnly
                ? """
                  SELECT id, type, title, message, is_read, read_at, created_at
                  FROM notifications
                  WHERE user_id = ? AND is_read = false
                  ORDER BY created_at DESC
                  LIMIT ?
                  """
                : """
                  SELECT id, type, title, message, is_read, read_at, created_at
                  FROM notifications
                  WHERE user_id = ?
                  ORDER BY created_at DESC
                  LIMIT ?
                  """;

        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> {
                    Timestamp readTs = rs.getTimestamp("read_at");
                    return new NotificationDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("type"),
                            rs.getString("title"),
                            rs.getString("message"),
                            rs.getBoolean("is_read"),
                            readTs == null ? null : readTs.toInstant(),
                            rs.getTimestamp("created_at").toInstant()
                    );
                },
                userId, safeLimit
        );
    }

    @Transactional(readOnly = true)
    public long countUnread(UUID userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = false",
                Long.class, userId
        );
        return count == null ? 0L : count;
    }

    @Transactional
    public NotificationDto markRead(UUID userId, UUID notificationId) {
        int updated = jdbcTemplate.update(
                """
                UPDATE notifications
                SET is_read = true, read_at = ?
                WHERE id = ? AND user_id = ?
                """,
                Timestamp.from(Instant.now(clock)), notificationId, userId
        );
        if (updated == 0) {
            throw new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Notification not found.");
        }
        return jdbcTemplate.queryForObject(
                """
                SELECT id, type, title, message, is_read, read_at, created_at
                FROM notifications
                WHERE id = ? AND user_id = ?
                """,
                (rs, rowNum) -> {
                    Timestamp readTs = rs.getTimestamp("read_at");
                    return new NotificationDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("type"),
                            rs.getString("title"),
                            rs.getString("message"),
                            rs.getBoolean("is_read"),
                            readTs == null ? null : readTs.toInstant(),
                            rs.getTimestamp("created_at").toInstant()
                    );
                },
                notificationId, userId
        );
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return jdbcTemplate.update(
                "UPDATE notifications SET is_read = true, read_at = ? WHERE user_id = ? AND is_read = false",
                Timestamp.from(Instant.now(clock)), userId
        );
    }
}
