package com.ledgerx.fraud.rule;

import com.ledgerx.fraud.entity.FraudAction;

import java.util.UUID;

public record FraudViolation(
        UUID ruleId,
        String ruleCode,
        FraudAction action,
        String reason
) {
}
