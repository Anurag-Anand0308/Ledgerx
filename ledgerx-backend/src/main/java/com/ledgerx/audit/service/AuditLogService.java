package com.ledgerx.audit.service;

import com.ledgerx.audit.dto.AuditLogDto;
import com.ledgerx.common.filter.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only audit log service backed by PostgreSQL immutability trigger (trg_audit_logs_immutable).
 */
@Service
public class AuditLogService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuditLogService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public void record(
            UUID actorUserId,
            String actorRole,
            String action,
            String targetType,
            UUID targetId,
            Map<String, Object> beforeState,
            Map<String, Object> afterState,
            String reason
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO audit_logs
                    (id, actor_user_id, actor_role, action, target_type, target_id,
                     request_id, before_state, after_state, reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?)
                """,
                UUID.randomUUID(),
                actorUserId,
                actorRole,
                action,
                targetType,
                targetId,
                MDC.get(RequestIdFilter.MDC_KEY),
                beforeState == null ? null : objectMapper.writeValueAsString(beforeState),
                afterState == null ? null : objectMapper.writeValueAsString(afterState),
                reason,
                Timestamp.from(Instant.now(clock))
        );
    }

    @Transactional(readOnly = true)
    public List<AuditLogDto> getRecent(int limit) {
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return jdbcTemplate.query(
                """
                SELECT id, actor_user_id, actor_role, action, target_type, target_id,
                       request_id, before_state::text AS before_state, after_state::text AS after_state,
                       reason, created_at
                FROM audit_logs
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new AuditLogDto(
                        rs.getObject("id", UUID.class),
                        rs.getObject("actor_user_id", UUID.class),
                        rs.getString("actor_role"),
                        rs.getString("action"),
                        rs.getString("target_type"),
                        rs.getObject("target_id", UUID.class),
                        rs.getString("request_id"),
                        rs.getString("before_state"),
                        rs.getString("after_state"),
                        rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant()
                ),
                safeLimit
        );
    }
}
