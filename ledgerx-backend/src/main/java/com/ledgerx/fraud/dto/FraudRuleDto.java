package com.ledgerx.fraud.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record FraudRuleDto(
        String ruleCode,
        String ruleType,
        String appliesToTxType,
        String thresholdAmount,
        Integer thresholdCount,
        Integer windowMinutes,
        String action,
        boolean enabled,
        Instant updatedAt
) {
}
