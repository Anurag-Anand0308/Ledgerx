package com.ledgerx.common.concurrency;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Retries transient database locking/deadlock failures (e.g., PostgreSQL SQLState 40P01, 55P03)
 * with bounded exponential backoff + jitter.
 *
 * IMPORTANT: Always wrap this OUTSIDE @Transactional / TransactionTemplate so each retry
 * executes inside a brand-new database transaction (LLD.md §5).
 */
@Component
public class DeadlockRetryExecutor {

    private static final Logger log = LoggerFactory.getLogger(DeadlockRetryExecutor.class);
    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MS = 25L;

    private final AtomicLong totalRetries = new AtomicLong();

    public <T> T executeWithRetry(Supplier<T> transactionalAction) {
        return executeWithRetry(DEFAULT_MAX_ATTEMPTS, transactionalAction);
    }

    public <T> T executeWithRetry(int maxAttempts, Supplier<T> transactionalAction) {
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return transactionalAction.get();
            } catch (ConcurrencyFailureException ex) {
                // Covers CannotAcquireLockException, PessimisticLockingFailureException, and deadlock SQLStates (40P01, 55P03).
                if (attempt == maxAttempts) {
                    log.warn("Concurrent lock/deadlock retries exhausted after {} attempts", maxAttempts);
                    throw new LedgerXException(
                            ErrorCode.CONCURRENT_UPDATE_RETRY_EXHAUSTED,
                            "Transaction conflicted with another concurrent update. Please retry.",
                            ex
                    );
                }
                totalRetries.incrementAndGet();
                long delayMs = (BASE_BACKOFF_MS * (1L << (attempt - 1))) + ThreadLocalRandom.current().nextLong(0, 20);
                log.warn("Retrying after lock/deadlock conflict (attempt {}/{}, backoff {}ms)",
                        attempt, maxAttempts, delayMs);
                sleepQuietly(delayMs);
            }
        }
        throw new IllegalStateException("Unreachable");
    }

    public long getTotalRetries() {
        return totalRetries.get();
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new LedgerXException(
                    ErrorCode.CONCURRENT_UPDATE_RETRY_EXHAUSTED,
                    "Operation interrupted while waiting to retry.",
                    ie
            );
        }
    }
}
