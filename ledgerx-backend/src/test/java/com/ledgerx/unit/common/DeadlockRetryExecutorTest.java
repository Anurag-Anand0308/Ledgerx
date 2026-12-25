package com.ledgerx.unit.common;

import com.ledgerx.common.concurrency.DeadlockRetryExecutor;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeadlockRetryExecutorTest {

    @Test
    void retriesTransientLockConflictAndSucceeds() {
        DeadlockRetryExecutor executor = new DeadlockRetryExecutor();
        AtomicInteger attempts = new AtomicInteger();

        String result = executor.executeWithRetry(() -> {
            if (attempts.incrementAndGet() < 2) {
                throw new CannotAcquireLockException("Simulated 40P01 deadlock");
            }
            return "OK";
        });

        assertThat(result).isEqualTo("OK");
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(executor.getTotalRetries()).isEqualTo(1);
    }

    @Test
    void throwsConflictWhenRetriesExhausted() {
        DeadlockRetryExecutor executor = new DeadlockRetryExecutor();
        assertThatThrownBy(() -> executor.executeWithRetry(3, () -> {
            throw new CannotAcquireLockException("Persistent lock conflict");
        }))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONCURRENT_UPDATE_RETRY_EXHAUSTED);
    }

    @Test
    void doesNotRetryBusinessException() {
        DeadlockRetryExecutor executor = new DeadlockRetryExecutor();
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> executor.executeWithRetry(() -> {
            attempts.incrementAndGet();
            throw new LedgerXException(ErrorCode.INSUFFICIENT_FUNDS, "Low balance");
        }))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);

        assertThat(attempts.get()).isEqualTo(1);
    }
}
