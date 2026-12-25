package com.ledgerx.refund.service;

import com.ledgerx.common.concurrency.DeadlockRetryExecutor;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.ledger.dto.LedgerLine;
import com.ledgerx.ledger.dto.LedgerPostingCommand;
import com.ledgerx.ledger.entity.EntryType;
import com.ledgerx.ledger.entity.LedgerAccount;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.ledger.service.LedgerPostingService;
import com.ledgerx.notification.dto.FinancialEventPayload;
import com.ledgerx.notification.outbox.OutboxEventService;
import com.ledgerx.refund.dto.RefundRequest;
import com.ledgerx.refund.dto.RefundResponseDto;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.transaction.service.TransactionReferenceGenerator;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.service.WalletMutationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class RefundService {

    private final TransactionRepository transactionRepository;
    private final TransactionReferenceGenerator referenceGenerator;
    private final WalletMutationService walletMutationService;
    private final LedgerAccountService ledgerAccountService;
    private final LedgerPostingService ledgerPostingService;
    private final TransactionTemplate transactionTemplate;
    private final DeadlockRetryExecutor deadlockRetryExecutor;
    private final OutboxEventService outboxEventService;
    private final Clock clock;

    public RefundService(
            TransactionRepository transactionRepository,
            TransactionReferenceGenerator referenceGenerator,
            WalletMutationService walletMutationService,
            LedgerAccountService ledgerAccountService,
            LedgerPostingService ledgerPostingService,
            TransactionTemplate transactionTemplate,
            DeadlockRetryExecutor deadlockRetryExecutor,
            OutboxEventService outboxEventService,
            Clock clock
    ) {
        this.transactionRepository = transactionRepository;
        this.referenceGenerator = referenceGenerator;
        this.walletMutationService = walletMutationService;
        this.ledgerAccountService = ledgerAccountService;
        this.ledgerPostingService = ledgerPostingService;
        this.transactionTemplate = transactionTemplate;
        this.deadlockRetryExecutor = deadlockRetryExecutor;
        this.outboxEventService = outboxEventService;
        this.clock = clock;
    }

    /**
     * Issues a partial or full refund linked to the original transaction (ADR-007).
     * Locks the original transaction row FOR UPDATE + both wallets in canonical UUID order
     * to prevent concurrent over-refunds and deadlocks.
     */
    public RefundResponseDto issueRefund(UUID actorUserId, UserRole actorRole, RefundRequest request) {
        BigDecimal refundAmount = MoneyUtils.requirePositiveInr(request.amount());
        String originalRef = request.originalTransactionReference().trim().toUpperCase();

        return deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
            Instant now = Instant.now(clock);
            Transaction original = transactionRepository.findByReferenceForUpdate(originalRef)
                    .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Original transaction not found."));

            if (original.getType() != TransactionType.MERCHANT_PAYMENT
                    && original.getType() != TransactionType.P2P_TRANSFER) {
                throw new LedgerXException(
                        ErrorCode.VALIDATION_FAILED,
                        "Only payment or transfer transactions can be refunded."
                );
            }
            if (original.getStatus() != TransactionStatus.SUCCESS) {
                throw new LedgerXException(
                        ErrorCode.INVALID_TRANSACTION_STATE,
                        "Only SUCCESS transactions can be refunded."
                );
            }

            Map<UUID, Wallet> locked = walletMutationService.lockWalletsInCanonicalOrder(
                    original.getSourceWalletId(),
                    original.getTargetWalletId()
            );
            Wallet originalSender = locked.get(original.getSourceWalletId());
            Wallet originalReceiver = locked.get(original.getTargetWalletId());

            if (actorRole != UserRole.ADMIN && !originalReceiver.getUserId().equals(actorUserId)) {
                throw new LedgerXException(
                        ErrorCode.FORBIDDEN,
                        "Only the receiving merchant or an administrator can refund this transaction."
                );
            }

            if (actorRole != UserRole.ADMIN) {
                originalReceiver.requireActive();
            }
            // Per ADR-008: FROZEN customer wallets CAN still receive incoming refunds.
            originalSender.requireCanReceiveRefund();

            // Guards cumulative refunded_amount <= original.amount under row lock.
            original.recordRefund(refundAmount, now);
            originalReceiver.debit(refundAmount, now);
            originalSender.credit(refundAmount, now);
            transactionRepository.save(original);

            Transaction refundTx = new Transaction(
                    UUID.randomUUID(),
                    referenceGenerator.generate(),
                    TransactionType.REFUND,
                    refundAmount,
                    originalReceiver.getId(),
                    originalSender.getId(),
                    original.getId(),
                    null,
                    "Refund: " + request.reason().trim(),
                    actorUserId,
                    now
            );
            refundTx.markProcessing(now);
            refundTx.markSuccess(now);
            transactionRepository.save(refundTx);

            LedgerAccount receiverAcc = ledgerAccountService.getByWalletId(originalReceiver.getId());
            LedgerAccount senderAcc = ledgerAccountService.getByWalletId(originalSender.getId());

            ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(refundTx.getId(), List.of(
                    new LedgerLine(receiverAcc.getId(), EntryType.DEBIT, refundAmount, "INR", originalReceiver.getBalance(),
                            "Refund for " + original.getReference()),
                    new LedgerLine(senderAcc.getId(), EntryType.CREDIT, refundAmount, "INR", originalSender.getBalance(),
                            "Refund received for " + original.getReference())
            )));

            outboxEventService.enqueueTransactionEvent(
                    "TRANSACTION",
                    refundTx.getId(),
                    "REFUND_COMPLETED",
                    "REFUND",
                    refundTx.getReference(),
                    List.of(
                            new FinancialEventPayload.NotificationTarget(
                                    originalSender.getUserId(),
                                    "Refund Received",
                                    "Received refund of INR " + MoneyUtils.format(refundAmount) + " for " + original.getReference() + "."
                            ),
                            new FinancialEventPayload.NotificationTarget(
                                    originalReceiver.getUserId(),
                                    "Refund Issued",
                                    "Issued refund of INR " + MoneyUtils.format(refundAmount) + " for " + original.getReference() + "."
                            )
                    )
            );

            BigDecimal remaining = original.getAmount().subtract(original.getRefundedAmount());
            return new RefundResponseDto(
                    refundTx.getReference(),
                    original.getReference(),
                    refundTx.getType(),
                    refundTx.getStatus(),
                    MoneyUtils.format(refundAmount),
                    MoneyUtils.format(original.getRefundedAmount()),
                    MoneyUtils.format(original.getAmount()),
                    MoneyUtils.format(remaining),
                    refundTx.getCreatedAt()
            );
        }));
    }

    /**
     * Admin full compensating reversal of an unrefunded SUCCESS transfer or merchant payment.
     */
    public RefundResponseDto reverseFullTransaction(UUID adminUserId, String reference, String reason) {
        String normalizedRef = reference.trim().toUpperCase();

        return deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
            Instant now = Instant.now(clock);
            Transaction original = transactionRepository.findByReferenceForUpdate(normalizedRef)
                    .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));

            if (original.getType() != TransactionType.P2P_TRANSFER
                    && original.getType() != TransactionType.MERCHANT_PAYMENT) {
                throw new LedgerXException(
                        ErrorCode.VALIDATION_FAILED,
                        "Only P2P transfers or merchant payments can be fully reversed."
                );
            }
            if (original.getStatus() != TransactionStatus.SUCCESS) {
                throw new LedgerXException(
                        ErrorCode.INVALID_TRANSACTION_STATE,
                        "Transaction cannot be reversed from status " + original.getStatus() + "."
                );
            }
            if (original.getRefundedAmount().compareTo(MoneyUtils.ZERO) > 0) {
                throw new LedgerXException(
                        ErrorCode.INVALID_TRANSACTION_STATE,
                        "Transaction already has partial refunds; issue a refund for the remaining amount instead."
                );
            }

            Map<UUID, Wallet> locked = walletMutationService.lockWalletsInCanonicalOrder(
                    original.getSourceWalletId(),
                    original.getTargetWalletId()
            );
            Wallet originalSender = locked.get(original.getSourceWalletId());
            Wallet originalReceiver = locked.get(original.getTargetWalletId());
            originalSender.requireCanReceiveRefund();

            BigDecimal amount = original.getAmount();
            originalReceiver.debit(amount, now);
            originalSender.credit(amount, now);
            original.markReversed(now);
            transactionRepository.save(original);

            Transaction reversalTx = new Transaction(
                    UUID.randomUUID(),
                    referenceGenerator.generate(),
                    TransactionType.REVERSAL,
                    amount,
                    originalReceiver.getId(),
                    originalSender.getId(),
                    original.getId(),
                    null,
                    "Admin reversal: " + reason.trim(),
                    adminUserId,
                    now
            );
            reversalTx.markProcessing(now);
            reversalTx.markSuccess(now);
            transactionRepository.save(reversalTx);

            LedgerAccount receiverAcc = ledgerAccountService.getByWalletId(originalReceiver.getId());
            LedgerAccount senderAcc = ledgerAccountService.getByWalletId(originalSender.getId());

            ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(reversalTx.getId(), List.of(
                    new LedgerLine(receiverAcc.getId(), EntryType.DEBIT, amount, "INR", originalReceiver.getBalance(),
                            "Reversal for " + original.getReference()),
                    new LedgerLine(senderAcc.getId(), EntryType.CREDIT, amount, "INR", originalSender.getBalance(),
                            "Reversal credit for " + original.getReference())
            )));

            return new RefundResponseDto(
                    reversalTx.getReference(),
                    original.getReference(),
                    reversalTx.getType(),
                    reversalTx.getStatus(),
                    MoneyUtils.format(amount),
                    MoneyUtils.format(MoneyUtils.ZERO),
                    MoneyUtils.format(amount),
                    MoneyUtils.format(MoneyUtils.ZERO),
                    reversalTx.getCreatedAt()
            );
        }));
    }

    @Transactional(readOnly = true)
    public RefundResponseDto getRefundByReference(String reference, UUID viewerUserId, UserRole viewerRole) {
        Transaction refundTx = transactionRepository.findByReference(reference.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Refund not found."));
        if (refundTx.getType() != TransactionType.REFUND && refundTx.getType() != TransactionType.REVERSAL) {
            throw new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Refund not found.");
        }

        if (viewerRole != UserRole.ADMIN) {
            Wallet viewerWallet = walletMutationService.getReadOnlyByUserId(viewerUserId);
            boolean participant = viewerWallet.getId().equals(refundTx.getSourceWalletId())
                    || viewerWallet.getId().equals(refundTx.getTargetWalletId());
            if (!participant) {
                throw new LedgerXException(ErrorCode.FORBIDDEN, "You are not authorized to view this refund.");
            }
        }

        Transaction original = transactionRepository.findById(refundTx.getParentTransactionId())
                .orElseThrow(() -> new LedgerXException(ErrorCode.INTERNAL_ERROR, "Parent transaction missing."));
        BigDecimal remaining = original.getAmount().subtract(original.getRefundedAmount());

        return new RefundResponseDto(
                refundTx.getReference(),
                original.getReference(),
                refundTx.getType(),
                refundTx.getStatus(),
                MoneyUtils.format(refundTx.getAmount()),
                MoneyUtils.format(original.getRefundedAmount()),
                MoneyUtils.format(original.getAmount()),
                MoneyUtils.format(remaining),
                refundTx.getCreatedAt()
        );
    }
}
