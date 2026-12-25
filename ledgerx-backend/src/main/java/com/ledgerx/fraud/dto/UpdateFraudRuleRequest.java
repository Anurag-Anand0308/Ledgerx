package com.ledgerx.fraud.dto;

import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record UpdateFraudRuleRequest(
        @Positive BigDecimal thresholdAmount,
        @Positive Integer thresholdCount,
        @Positive Integer windowMinutes,
        boolean enabled
) {
}
