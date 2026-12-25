package com.ledgerx.unit.fraud;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.fraud.entity.FraudAction;
import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.entity.FraudRuleType;
import com.ledgerx.fraud.repository.FraudRuleRepository;
import com.ledgerx.fraud.rule.FraudCheckContext;
import com.ledgerx.fraud.rule.MaxSingleAmountEvaluator;
import com.ledgerx.fraud.rule.MinSingleAmountEvaluator;
import com.ledgerx.fraud.rule.RollingDailyAmountEvaluator;
import com.ledgerx.fraud.service.FraudEvaluationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FraudRulesUnitTest {

    @Mock
    private FraudRuleRepository fraudRuleRepository;

    private FraudEvaluationService service() {
        return new FraudEvaluationService(
                fraudRuleRepository,
                List.of(
                        new MinSingleAmountEvaluator(),
                        new MaxSingleAmountEvaluator(),
                        new RollingDailyAmountEvaluator()
                )
        );
    }

    private void stubDefaultRules() {
        Instant now = Instant.parse("2026-12-25T10:00:00Z");
        when(fraudRuleRepository.findAllByEnabledTrueOrderByRuleCodeAsc()).thenReturn(List.of(
                new FraudRule(UUID.randomUUID(), "DAILY_OUTGOING_CAP", FraudRuleType.DAILY_AMOUNT_LIMIT, null,
                        new BigDecimal("100000.00"), null, 1440, FraudAction.HARD_BLOCK, true, now),
                new FraudRule(UUID.randomUUID(), "MAX_TX_AMOUNT", FraudRuleType.MAX_SINGLE_TX, null,
                        new BigDecimal("50000.00"), null, null, FraudAction.HARD_BLOCK, true, now),
                new FraudRule(UUID.randomUUID(), "MIN_TX_AMOUNT", FraudRuleType.MIN_SINGLE_TX, null,
                        new BigDecimal("1.00"), null, null, FraudAction.HARD_BLOCK, true, now)
        ));
    }

    @Test
    void blocksBelowMinAndAboveMaxAndExceedingDailyCap() {
        stubDefaultRules();
        FraudEvaluationService svc = service();

        assertThatThrownBy(() -> svc.evaluateAndEnforceHardBlocks(
                new FraudCheckContext(UUID.randomUUID(), "P2P_TRANSFER", new BigDecimal("0.50"), true, BigDecimal.ZERO, 0)
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        assertThatThrownBy(() -> svc.evaluateAndEnforceHardBlocks(
                new FraudCheckContext(UUID.randomUUID(), "P2P_TRANSFER", new BigDecimal("50000.01"), true, BigDecimal.ZERO, 0)
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        assertThatThrownBy(() -> svc.evaluateAndEnforceHardBlocks(
                new FraudCheckContext(UUID.randomUUID(), "P2P_TRANSFER", new BigDecimal("10001.00"), true, new BigDecimal("90000.00"), 0)
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);
    }

    @Test
    void allowsExactBoundaryAndIgnoresDailyCapForDeposits() {
        stubDefaultRules();
        FraudEvaluationService svc = service();

        assertThatCode(() -> svc.evaluateAndEnforceHardBlocks(
                new FraudCheckContext(UUID.randomUUID(), "P2P_TRANSFER", new BigDecimal("10000.00"), true, new BigDecimal("90000.00"), 0)
        )).doesNotThrowAnyException();

        assertThatCode(() -> svc.evaluateAndEnforceHardBlocks(
                new FraudCheckContext(UUID.randomUUID(), "DEPOSIT", new BigDecimal("50000.00"), false, new BigDecimal("100000.00"), 0)
        )).doesNotThrowAnyException();
    }
}
