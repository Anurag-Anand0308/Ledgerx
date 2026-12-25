package com.ledgerx.fraud.rule;

import java.math.BigDecimal;
import java.util.UUID;

public record FraudCheckContext(
        UUID userId,
        String txType,
        BigDecimal amount,
        boolean outgoing,
        BigDecimal rolling24hOutgoingTotal,
        long recentTxCountInWindow
) {
}
