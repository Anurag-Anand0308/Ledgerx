package com.ledgerx.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationDto(
        UUID id,
        String type,
        String title,
        String message,
        boolean read,
        Instant readAt,
        Instant createdAt
) {
}
