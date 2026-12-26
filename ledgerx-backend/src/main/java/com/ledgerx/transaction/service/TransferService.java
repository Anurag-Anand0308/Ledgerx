package com.ledgerx.transaction.service;

import com.ledgerx.common.concurrency.DeadlockRetryExecutor;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.fraud.rule.FraudCheckContext;
import com.ledgerx.fraud.rule.FraudViolation;
import com.ledgerx.fraud.service.FraudAlertService;
import com.ledgerx.fraud.service.FraudEvaluationService;
import com.ledgerx.ledger.dto.LedgerLine;
import com.ledgerx.ledger.dto.LedgerPostingCommand;
import com.ledgerx.ledger.entity.EntryType;
import com.ledgerx.ledger.entity.LedgerAccount;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.ledger.service.LedgerPostingService;
import com.ledgerx.notification.dto.FinancialEventPayload;
import com.ledgerx.notification.outbox.OutboxEventService;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.dto.TransferRequest;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.service.WalletMutationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class TransferService {

    private final WalletMutationService walletMutationService;
    private final LedgerAccountService ledgerAccountService;
    private final LedgerPostingService ledgerPostingService;
    private final TransactionRecordService transactionRecordService;
    private final TransactionRepository transactionRepository;
    private final TransactionTemplate transactionTemplate;
    private final DeadlockRetryExecutor deadlockRetryExecutor;
    private final FraudEvaluationService fraudEvaluationService;
    private final FraudAlertService fraudAlertService;
    private final OutboxEventService outboxEventService;
    private final Clock clock;

    public TransferService(
            WalletMutationService walletMutationService,
            LedgerAccountService ledgerAccountService,
            LedgerPostingService ledgerPostingService,
            TransactionRecordService transactionRecordService,
            TransactionRepository transactionRepository,
            TransactionTemplate transactionTemplate,
            DeadlockRetryExecutor deadlockRetryExecutor,
            FraudEvaluationService fraudEvaluationService,
            FraudAlertService fraudAlertService,
            OutboxEventService outboxEventService,
            Clock clock
    ) {
        this.walletMutationService = walletMutationService;
        this.ledgerAccountService = ledgerAccountService;
        this.ledgerPostingService = ledgerPostingService;
        this.transactionRecordService = transactionRecordService;
        this.transactionRepository = transactionRepository;
        this.transactionTemplate = transactionTemplate;
        this.deadlockRetryExecutor = deadlockRetryExecutor;
        this.fraudEvaluationService = fraudEvaluationService;
        this.fraudAlertService = fraudAlertService;
        this.outboxEventService = outboxEventService;
        this.clock = clock;
    }

    public TransactionResponseDto transfer(UUID senderUserId, TransferRequest request) {
        BigDecimal amount = MoneyUtils.requirePositiveInr(request.amount());
        Wallet senderPreview = walletMutationService.getReadOnlyByUserId(senderUserId);
        Wallet receiverPreview = walletMutationService.getReadOnlyByCode(request.recipientWalletCode());

        if (senderPreview.getId().equals(receiverPreview.getId())) {
            throw new LedgerXException(ErrorCode.SELF_TRANSFER_NOT_ALLOWED, "Cannot transfer funds to your own wallet.");
        }

        Transaction initiated = transactionRecordService.createInitiated(
                TransactionType.P2P_TRANSFER,
                amount,
                senderPreview.getId(),
                receiverPreview.getId(),
                null,
                null,
                sanitizeNote(request.description()),
                senderUserId
        );

        try {
            return deadlockRetryExecutor.executeWithRetry(() ->
                    executeAtomicTransfer(initiated.getId(), senderPreview.getId(), receiverPreview.getId(), amount)
            );
        } catch (LedgerXException ex) {
            transactionRecordService.markFailed(initiated.getId(), ex.getErrorCode().name(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            transactionRecordService.markFailed(initiated.getId(), ErrorCode.INTERNAL_ERROR.name(), "Transfer failed.");
            throw ex;
        }
    }

    /**
     * Admin approval path for a velocity-flagged PENDING_REVIEW transfer.
     */
    public TransactionResponseDto executeApprovedHeldTransfer(UUID transactionId) {
        return deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
            Instant now = Instant.now(clock);
            Transaction tx = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
            if (tx.getStatus() != TransactionStatus.PENDING_REVIEW) {
                throw new LedgerXException(ErrorCode.INVALID_TRANSACTION_STATE, "Transaction is not pending review.");
            }

            Map<UUID, Wallet> locked = walletMutationService.lockWalletsInCanonicalOrder(
                    tx.getSourceWalletId(), tx.getTargetWalletId()
            );
            Wallet sender = locked.get(tx.getSourceWalletId());
            Wallet receiver = locked.get(tx.getTargetWalletId());
            sender.requireActive();
            receiver.requireActive();

            return finalizeTransferPosting(tx, sender, receiver, tx.getAmount(), now);
        }));
    }

    /**
     * Admin rejection path for a velocity-flagged PENDING_REVIEW transfer.
     */
    public void rejectHeldTransfer(UUID transactionId, String reason) {
        transactionRecordService.markFailed(transactionId, "FRAUD_REJECTED", reason);
    }

    private TransactionResponseDto executeAtomicTransfer(
            UUID transactionId,
            UUID senderWalletId,
            UUID receiverWalletId,
            BigDecimal amount
    ) {
        return transactionTemplate.execute(status -> {
            Instant now = Instant.now(clock);
            // Lock both wallets in ascending UUID order to prevent A->B / B->A deadlocks (ADR-005).
            Map<UUID, Wallet> locked = walletMutationService.lockWalletsInCanonicalOrder(senderWalletId, receiverWalletId);
            Wallet sender = locked.get(senderWalletId);
            Wallet receiver = locked.get(receiverWalletId);

            sender.requireActive();
            receiver.requireActive();

            // Evaluate rolling 24h limit + velocity INSIDE the sender wallet lock to prevent concurrent bypass!
            BigDecimal rolling24h = transactionRepository.sumOutgoingAmountSince(
                    sender.getUserId(), now.minus(Duration.ofHours(24))
            );
            int windowMins = fraudAlertService.getVelocityWindowMinutesOrDefault();
            long recentCount = transactionRepository.countOutgoingSince(
                    sender.getUserId(), now.minus(Duration.ofMinutes(windowMins))
            );
            Optional<FraudViolation> holdViolation = fraudEvaluationService.evaluateAndEnforceHardBlocks(
                    new FraudCheckContext(sender.getUserId(), TransactionType.P2P_TRANSFER.name(), amount, true, rolling24h, recentCount)
            );

            Transaction tx = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));

            if (holdViolation.isPresent()) {
                tx.markPendingReview(now);
                transactionRepository.save(tx);
                fraudAlertService.createAlert(tx.getId(), holdViolation.get().ruleId(), "HIGH");
                Map<UUID, String> names = walletMutationService.getWalletDisplayNamesByIds(List.of(sender.getId(), receiver.getId()));
                return new TransactionResponseDto(
                        tx.getReference(),
                        tx.getType(),
                        tx.getStatus(),
                        MoneyUtils.format(tx.getAmount()),
                        tx.getCurrency(),
                        sender.getWalletCode(),
                        receiver.getWalletCode(),
                        tx.getDescription(),
                        MoneyUtils.format(sender.getBalance()),
                        null,
                        null,
                        tx.getCreatedAt(),
                        null,
                        names.get(sender.getId()),
                        names.get(receiver.getId())
                );
            }

            return finalizeTransferPosting(tx, sender, receiver, amount, now);
        });
    }

    private TransactionResponseDto finalizeTransferPosting(
            Transaction tx,
            Wallet sender,
            Wallet receiver,
            BigDecimal amount,
            Instant now
    ) {
        sender.debit(amount, now);
        receiver.credit(amount, now);

        tx.markProcessing(now);
        tx.markSuccess(now);
        transactionRepository.save(tx);

        LedgerAccount senderAcc = ledgerAccountService.getByWalletId(sender.getId());
        LedgerAccount receiverAcc = ledgerAccountService.getByWalletId(receiver.getId());

        ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(tx.getId(), List.of(
                new LedgerLine(senderAcc.getId(), EntryType.DEBIT, amount, "INR", sender.getBalance(), "Transfer to " + receiver.getWalletCode()),
                new LedgerLine(receiverAcc.getId(), EntryType.CREDIT, amount, "INR", receiver.getBalance(), "Transfer from " + sender.getWalletCode())
        )));

        Map<UUID, String> names = walletMutationService.getWalletDisplayNamesByIds(List.of(sender.getId(), receiver.getId()));
        String senderName = names.getOrDefault(sender.getId(), sender.getWalletCode());
        String receiverName = names.getOrDefault(receiver.getId(), receiver.getWalletCode());

        outboxEventService.enqueueTransactionEvent(
                "TRANSACTION",
                tx.getId(),
                "TRANSFER_COMPLETED",
                "TRANSFER",
                tx.getReference(),
                List.of(
                        new FinancialEventPayload.NotificationTarget(
                                sender.getUserId(),
                                "Transfer Sent",
                                "Sent INR " + MoneyUtils.format(amount) + " to " + receiverName + " (Ref: " + tx.getReference() + ")."
                        ),
                        new FinancialEventPayload.NotificationTarget(
                                receiver.getUserId(),
                                "Transfer Received",
                                "Received INR " + MoneyUtils.format(amount) + " from " + senderName + " (Ref: " + tx.getReference() + ")."
                        )
                )
        );

        return new TransactionResponseDto(
                tx.getReference(),
                tx.getType(),
                tx.getStatus(),
                MoneyUtils.format(tx.getAmount()),
                tx.getCurrency(),
                sender.getWalletCode(),
                receiver.getWalletCode(),
                tx.getDescription(),
                MoneyUtils.format(sender.getBalance()),
                null,
                null,
                tx.getCreatedAt(),
                tx.getCompletedAt(),
                senderName,
                receiverName
        );
    }

    private String sanitizeNote(String note) {
        if (note == null || note.isBlank()) {
            return "Peer-to-peer transfer";
        }
        return note.trim();
    }
}
