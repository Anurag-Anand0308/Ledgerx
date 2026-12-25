package com.ledgerx.transaction.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Isolated REQUIRES_NEW persistence service so INITIATED and FAILED transaction records
 * survive when the outer financial posting transaction rolls back (LLD.md §6).
 */
@Service
public class TransactionRecordService {

    private final TransactionRepository transactionRepository;
    private final TransactionReferenceGenerator referenceGenerator;
    private final Clock clock;

    public TransactionRecordService(
            TransactionRepository transactionRepository,
            TransactionReferenceGenerator referenceGenerator,
            Clock clock
    ) {
        this.transactionRepository = transactionRepository;
        this.referenceGenerator = referenceGenerator;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Transaction createInitiated(
            TransactionType type,
            BigDecimal amount,
            UUID sourceWalletId,
            UUID targetWalletId,
            UUID parentTransactionId,
            UUID paymentRequestId,
            String description,
            UUID initiatedByUserId
    ) {
        String reference = referenceGenerator.generate();
        Transaction tx = new Transaction(
                UUID.randomUUID(),
                reference,
                type,
                amount,
                sourceWalletId,
                targetWalletId,
                parentTransactionId,
                paymentRequestId,
                description,
                initiatedByUserId,
                Instant.now(clock)
        );
        return transactionRepository.save(tx);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Transaction markFailed(UUID transactionId, String failureCode, String failureReason) {
        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
        if (tx.getStatus() != TransactionStatus.FAILED) {
            tx.markFailed(failureCode, failureReason, Instant.now(clock));
        }
        return transactionRepository.save(tx);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Transaction markPendingReview(UUID transactionId) {
        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
        tx.markPendingReview(Instant.now(clock));
        return transactionRepository.save(tx);
    }
}
