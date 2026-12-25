package com.ledgerx.unit.transaction;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.service.TransactionReferenceGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionStateMachineTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");

    private Transaction sampleDeposit() {
        return new Transaction(
                UUID.randomUUID(),
                "LDX-TX-20261225-ABCD2345",
                TransactionType.DEPOSIT,
                new BigDecimal("1000.00"),
                null,
                UUID.randomUUID(),
                null,
                null,
                "Test deposit",
                UUID.randomUUID(),
                NOW
        );
    }

    @Test
    void allowsValidLifecycleAndSetsCompletedAt() {
        Transaction tx = sampleDeposit();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.INITIATED);
        assertThat(tx.getCompletedAt()).isNull();

        tx.markProcessing(NOW.plusSeconds(1));
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.PROCESSING);
        assertThat(tx.getCompletedAt()).isNull();

        tx.markSuccess(NOW.plusSeconds(2));
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
        assertThat(tx.getCompletedAt()).isEqualTo(NOW.plusSeconds(2));

        tx.markReversed(NOW.plusSeconds(10));
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REVERSED);
    }

    @Test
    void allowsPendingReviewResolutionPath() {
        Transaction tx = sampleDeposit();
        tx.markPendingReview(NOW.plusSeconds(1));
        tx.markProcessing(NOW.plusSeconds(5));
        tx.markSuccess(NOW.plusSeconds(6));
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.SUCCESS);
    }

    @Test
    void rejectsIllegalStateTransitions() {
        Transaction tx = sampleDeposit();
        // Cannot skip PROCESSING straight to SUCCESS
        assertThatThrownBy(() -> tx.markSuccess(NOW))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_TRANSACTION_STATE);

        tx.markFailed("LIMIT_EXCEEDED", "Limit breached", NOW);
        assertThat(tx.getStatus().isTerminal()).isTrue();
        assertThatThrownBy(() -> tx.markProcessing(NOW))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_TRANSACTION_STATE);
    }

    @Test
    void enforcesCumulativeRefundLimit() {
        Transaction tx = sampleDeposit();
        tx.markProcessing(NOW);
        tx.markSuccess(NOW);

        tx.recordRefund(new BigDecimal("400.00"), NOW);
        tx.recordRefund(new BigDecimal("600.00"), NOW);
        assertThat(tx.getRefundedAmount()).isEqualTo(new BigDecimal("1000.00"));

        assertThatThrownBy(() -> tx.recordRefund(new BigDecimal("0.01"), NOW))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REFUND_LIMIT_EXCEEDED);
    }

    @Test
    void generatesDatedReferenceCodes() {
        TransactionReferenceGenerator gen =
                new TransactionReferenceGenerator(Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(gen.generate()).matches("^LDX-TX-20261225-[2-9A-HJ-NP-Z]{8}$");
    }
}
