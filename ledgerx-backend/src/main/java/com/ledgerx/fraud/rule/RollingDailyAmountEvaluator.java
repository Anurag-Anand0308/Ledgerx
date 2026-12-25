package com.ledgerx.fraud.rule;

import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

@Component
public class RollingDailyAmountEvaluator implements FraudRuleEvaluator {

    @Override
    public FraudRuleType supportedType() {
        return FraudRuleType.DAILY_AMOUNT_LIMIT;
    }

    @Override
    public Optional<FraudViolation> evaluate(FraudCheckContext context, FraudRule rule) {
        if (!context.outgoing() || rule.getThresholdAmount() == null) {
            return Optional.empty();
        }
        BigDecimal currentTotal = context.rolling24hOutgoingTotal() == null
                ? MoneyUtils.ZERO
                : context.rolling24hOutgoingTotal();
        BigDecimal projected = currentTotal.add(context.amount());
        if (projected.compareTo(rule.getThresholdAmount()) > 0) {
            return Optional.of(new FraudViolation(
                    rule.getId(),
                    rule.getRuleCode(),
                    rule.getAction(),
                    "Rolling 24-hour outgoing limit of INR " + MoneyUtils.format(rule.getThresholdAmount()) + " would be exceeded."
            ));
        }
        return Optional.empty();
    }
}
