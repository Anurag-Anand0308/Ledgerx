package com.ledgerx.ledger.dto;

import java.util.List;
import java.util.UUID;

public record LedgerPostingCommand(
        UUID transactionId,
        List<LedgerLine> lines
) {
}
