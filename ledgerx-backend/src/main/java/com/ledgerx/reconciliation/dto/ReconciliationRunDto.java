package com.ledgerx.reconciliation.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationRunDto(
        UUID id,
        String runType,
        String status,
        int walletsChecked,
        int discrepanciesFound,
        String globalDebitTotal,
        String globalCreditTotal,
        UUID triggeredByUserId,
        Instant startedAt,
        Instant completedAt,
        List<ReconciliationDiscrepancyDto> discrepancies
) {
}
