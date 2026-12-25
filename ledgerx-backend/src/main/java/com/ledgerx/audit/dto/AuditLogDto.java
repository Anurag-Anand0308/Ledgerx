package com.ledgerx.audit.dto;

import java.time.Instant;
import java.util.UUID;

public record AuditLogDto(
        UUID id,
        UUID actorUserId,
        String actorRole,
        String action,
        String targetType,
        UUID targetId,
        String requestId,
        String beforeState,
        String afterState,
        String reason,
        Instant createdAt
) {
}
