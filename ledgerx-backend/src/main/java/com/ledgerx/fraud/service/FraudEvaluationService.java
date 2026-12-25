package com.ledgerx.fraud.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.fraud.entity.FraudAction;
import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;
import com.ledgerx.fraud.repository.FraudRuleRepository;
import com.ledgerx.fraud.rule.FraudCheckContext;
import com.ledgerx.fraud.rule.FraudRuleEvaluator;
import com.ledgerx.fraud.rule.FraudViolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class FraudEvaluationService {

    private final FraudRuleRepository fraudRuleRepository;
    private final Map<FraudRuleType, FraudRuleEvaluator> evaluatorsByType;

    public FraudEvaluationService(
            FraudRuleRepository fraudRuleRepository,
            List<FraudRuleEvaluator> evaluators
    ) {
        this.fraudRuleRepository = fraudRuleRepository;
        this.evaluatorsByType = new EnumMap<>(FraudRuleType.class);
        for (FraudRuleEvaluator evaluator : evaluators) {
            this.evaluatorsByType.put(evaluator.supportedType(), evaluator);
        }
    }

    /**
     * Evaluates all enabled rules matching the transaction type.
     * Throws LIMIT_EXCEEDED immediately on HARD_BLOCK violations; returns any HOLD_REVIEW violation
     * so Phase 4 can route suspicious transactions to PENDING_REVIEW.
     */
    @Transactional(readOnly = true)
    public Optional<FraudViolation> evaluateAndEnforceHardBlocks(FraudCheckContext context) {
        List<FraudRule> rules = fraudRuleRepository.findAllByEnabledTrueOrderByRuleCodeAsc();
        Optional<FraudViolation> holdViolation = Optional.empty();

        for (FraudRule rule : rules) {
            if (!rule.appliesTo(context.txType())) {
                continue;
            }
            FraudRuleEvaluator evaluator = evaluatorsByType.get(rule.getRuleType());
            if (evaluator == null) {
                continue;
            }
            Optional<FraudViolation> hit = evaluator.evaluate(context, rule);
            if (hit.isPresent()) {
                FraudViolation violation = hit.get();
                if (violation.action() == FraudAction.HARD_BLOCK) {
                    throw new LedgerXException(ErrorCode.LIMIT_EXCEEDED, violation.reason());
                }
                if (holdViolation.isEmpty()) {
                    holdViolation = Optional.of(violation);
                }
            }
        }
        return holdViolation;
    }
}
