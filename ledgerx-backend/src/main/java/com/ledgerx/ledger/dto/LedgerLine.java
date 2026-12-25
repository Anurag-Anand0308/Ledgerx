package com.ledgerx.ledger.dto;

import com.ledgerx.ledger.entity.EntryType;

import java.math.BigDecimal;
import java.util.UUID;

public record LedgerLine(
        UUID ledgerAccountId,
        EntryType entryType,
        BigDecimal amount,
        String currency,
        BigDecimal balanceAfter,
        String description
) {
}
