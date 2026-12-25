package com.ledgerx.ledger.dto;

import com.ledgerx.ledger.entity.EntryType;

import java.time.Instant;
import java.util.UUID;

public record LedgerEntryDto(
        UUID id,
        UUID transactionId,
        UUID ledgerAccountId,
        EntryType entryType,
        String amount,
        String currency,
        String balanceAfter,
        String description,
        Instant createdAt
) {
}
