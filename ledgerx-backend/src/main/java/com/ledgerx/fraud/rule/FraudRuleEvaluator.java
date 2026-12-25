package com.ledgerx.fraud.rule;

import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;

import java.util.Optional;

public interface FraudRuleEvaluator {

    FraudRuleType supportedType();

    Optional<FraudViolation> evaluate(FraudCheckContext context, FraudRule rule);
}
