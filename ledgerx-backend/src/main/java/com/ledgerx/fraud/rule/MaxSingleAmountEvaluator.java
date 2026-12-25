package com.ledgerx.fraud.rule;

import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class MaxSingleAmountEvaluator implements FraudRuleEvaluator {

    @Override
    public FraudRuleType supportedType() {
        return FraudRuleType.MAX_SINGLE_TX;
    }

    @Override
    public Optional<FraudViolation> evaluate(FraudCheckContext context, FraudRule rule) {
        if (rule.getThresholdAmount() == null) {
            return Optional.empty();
        }
        if (context.amount().compareTo(rule.getThresholdAmount()) > 0) {
            return Optional.of(new FraudViolation(
                    rule.getId(),
                    rule.getRuleCode(),
                    rule.getAction(),
                    "Amount exceeds single-transaction limit of INR " + MoneyUtils.format(rule.getThresholdAmount()) + "."
            ));
        }
        return Optional.empty();
    }
}
