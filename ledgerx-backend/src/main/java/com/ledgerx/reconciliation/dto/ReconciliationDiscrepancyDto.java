package com.ledgerx.reconciliation.dto;

import java.time.Instant;
import java.util.UUID;

public record ReconciliationDiscrepancyDto(
        UUID id,
        String discrepancyType,
        UUID walletId,
        UUID transactionId,
        String storedValue,
        String ledgerDerivedValue,
        String delta,
        String resolutionStatus,
        Instant createdAt
) {
}
