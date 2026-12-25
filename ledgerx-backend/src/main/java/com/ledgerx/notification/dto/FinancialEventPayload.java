package com.ledgerx.notification.dto;

import java.util.List;
import java.util.UUID;

/**
 * Self-contained async notification event envelope written to outbox_events
 * inside the financial commit transaction (ADR-009).
 */
public record FinancialEventPayload(
        UUID eventId,
        String eventType,
        String notificationType,
        String transactionReference,
        List<NotificationTarget> targets
) {
    public record NotificationTarget(UUID userId, String title, String message) {
    }
}
