package com.ledgerx.fraud.dto;

import java.time.Instant;
import java.util.UUID;

public record FraudAlertDto(
        UUID id,
        UUID transactionId,
        String transactionReference,
        UUID fraudRuleId,
        String ruleCode,
        String severity,
        String reviewStatus,
        UUID reviewedByUserId,
        String reviewNotes,
        Instant createdAt,
        Instant reviewedAt
) {
}
