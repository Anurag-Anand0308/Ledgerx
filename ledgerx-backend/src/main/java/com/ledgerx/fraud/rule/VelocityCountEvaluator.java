package com.ledgerx.fraud.rule;

import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class VelocityCountEvaluator implements FraudRuleEvaluator {

    @Override
    public FraudRuleType supportedType() {
        return FraudRuleType.VELOCITY_COUNT;
    }

    @Override
    public Optional<FraudViolation> evaluate(FraudCheckContext context, FraudRule rule) {
        if (!context.outgoing() || rule.getThresholdCount() == null) {
            return Optional.empty();
        }
        if (context.recentTxCountInWindow() >= rule.getThresholdCount()) {
            int mins = rule.getWindowMinutes() == null ? 10 : rule.getWindowMinutes();
            return Optional.of(new FraudViolation(
                    rule.getId(),
                    rule.getRuleCode(),
                    rule.getAction(),
                    "High transaction velocity: %d outgoing transactions within %d minutes."
                            .formatted(context.recentTxCountInWindow(), mins)
            ));
        }
        return Optional.empty();
    }
}
