package com.ledgerx.transaction.service;

import com.ledgerx.common.concurrency.DeadlockRetryExecutor;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.fraud.rule.FraudCheckContext;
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
import com.ledgerx.transaction.dto.WithdrawalRequest;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.gateway.GatewayOutcomeHint;
import com.ledgerx.transaction.gateway.GatewayResult;
import com.ledgerx.transaction.gateway.SimulatedPaymentGateway;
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
import java.util.UUID;

@Service
public class WithdrawalService {

    private final WalletMutationService walletMutationService;
    private final LedgerAccountService ledgerAccountService;
    private final LedgerPostingService ledgerPostingService;
    private final TransactionRecordService transactionRecordService;
    private final TransactionReferenceGenerator referenceGenerator;
    private final TransactionRepository transactionRepository;
    private final SimulatedPaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final DeadlockRetryExecutor deadlockRetryExecutor;
    private final FraudEvaluationService fraudEvaluationService;
    private final OutboxEventService outboxEventService;
    private final Clock clock;

    public WithdrawalService(
            WalletMutationService walletMutationService,
            LedgerAccountService ledgerAccountService,
            LedgerPostingService ledgerPostingService,
            TransactionRecordService transactionRecordService,
            TransactionReferenceGenerator referenceGenerator,
            TransactionRepository transactionRepository,
            SimulatedPaymentGateway paymentGateway,
            TransactionTemplate transactionTemplate,
            DeadlockRetryExecutor deadlockRetryExecutor,
            FraudEvaluationService fraudEvaluationService,
            OutboxEventService outboxEventService,
            Clock clock
    ) {
        this.walletMutationService = walletMutationService;
        this.ledgerAccountService = ledgerAccountService;
        this.ledgerPostingService = ledgerPostingService;
        this.transactionRecordService = transactionRecordService;
        this.referenceGenerator = referenceGenerator;
        this.transactionRepository = transactionRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = transactionTemplate;
        this.deadlockRetryExecutor = deadlockRetryExecutor;
        this.fraudEvaluationService = fraudEvaluationService;
        this.outboxEventService = outboxEventService;
        this.clock = clock;
    }

    public TransactionResponseDto withdraw(UUID userId, WithdrawalRequest request, GatewayOutcomeHint mockHint) {
        BigDecimal amount = MoneyUtils.requirePositiveInr(request.amount());
        String maskedDest = maskDestination(request.destinationReference());
        Wallet previewWallet = walletMutationService.getReadOnlyByUserId(userId);
        previewWallet.requireActive();

        // Step 1: Commit INITIATED record independently.
        Transaction initiated = transactionRecordService.createInitiated(
                TransactionType.WITHDRAWAL,
                amount,
                previewWallet.getId(),
                null,
                null,
                null,
                buildDescription(request.description(), maskedDest),
                userId
        );

        // Step 2: Atomically lock wallet, debit balance (prevents double-spend while payout runs), and post ledger.
        BigDecimal balanceAfterDebit;
        try {
            balanceAfterDebit = deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
                Instant now = Instant.now(clock);
                Wallet lockedWallet = walletMutationService.lockWallet(previewWallet.getId());
                lockedWallet.requireActive();

                // Evaluate rolling 24h limit INSIDE the wallet lock to stop concurrent bypass!
                BigDecimal rolling24h = transactionRepository.sumOutgoingAmountSince(
                        userId, now.minus(Duration.ofHours(24))
                );
                fraudEvaluationService.evaluateAndEnforceHardBlocks(new FraudCheckContext(
                        userId, TransactionType.WITHDRAWAL.name(), amount, true, rolling24h, 0
                ));

                lockedWallet.debit(amount, now);

                Transaction tx = transactionRepository.findById(initiated.getId())
                        .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
                tx.markProcessing(now);
                transactionRepository.save(tx);

                LedgerAccount walletAccount = ledgerAccountService.getByWalletId(lockedWallet.getId());
                LedgerAccount clearingAccount = ledgerAccountService.getClearingAccount(LedgerAccountService.SYS_WITHDRAWAL_CLEARING);

                ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(tx.getId(), List.of(
                        new LedgerLine(walletAccount.getId(), EntryType.DEBIT, amount, "INR", lockedWallet.getBalance(), "Withdrawal hold from " + lockedWallet.getWalletCode()),
                        new LedgerLine(clearingAccount.getId(), EntryType.CREDIT, amount, "INR", null, "Simulated withdrawal clearing")
                )));

                return lockedWallet.getBalance();
            }));
        } catch (LedgerXException ex) {
            transactionRecordService.markFailed(initiated.getId(), ex.getErrorCode().name(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            transactionRecordService.markFailed(initiated.getId(), ErrorCode.INTERNAL_ERROR.name(), "Withdrawal debit failed.");
            throw ex;
        }

        // Step 3: Call simulated bank payout OUTSIDE any DB lock!
        GatewayResult payoutResult = paymentGateway.payoutWithdrawal(initiated.getReference(), amount, maskedDest, mockHint);
        if (payoutResult.success()) {
            return transactionTemplate.execute(status -> {
                Instant now = Instant.now(clock);
                Transaction tx = transactionRepository.findById(initiated.getId()).orElseThrow();
                tx.recordExternalDetails(payoutResult.provider(), payoutResult.externalReference(), now);
                tx.markSuccess(now);
                transactionRepository.save(tx);
                outboxEventService.enqueueTransactionEvent(
                        "TRANSACTION",
                        tx.getId(),
                        "WITHDRAWAL_COMPLETED",
                        "WITHDRAWAL",
                        tx.getReference(),
                        List.of(new FinancialEventPayload.NotificationTarget(
                                userId,
                                "Withdrawal Completed",
                                "INR " + MoneyUtils.format(amount) + " withdrawn from " + previewWallet.getWalletCode() + " (Ref: " + tx.getReference() + ")."
                        ))
                );
                return new TransactionResponseDto(
                        tx.getReference(),
                        tx.getType(),
                        tx.getStatus(),
                        MoneyUtils.format(tx.getAmount()),
                        tx.getCurrency(),
                        previewWallet.getWalletCode(),
                        null,
                        tx.getDescription(),
                        MoneyUtils.format(balanceAfterDebit),
                        tx.getExternalReference(),
                        null,
                        tx.getCreatedAt(),
                        tx.getCompletedAt()
                );
            });
        }

        // Step 4: Payout failed -> compensate with linked REVERSAL transaction & credit funds back atomically!
        deadlockRetryExecutor.executeWithRetry(() -> {
            transactionTemplate.executeWithoutResult(status -> {
            Instant now = Instant.now(clock);
            Wallet lockedWallet = walletMutationService.lockWallet(previewWallet.getId());
            lockedWallet.credit(amount, now);

            Transaction original = transactionRepository.findById(initiated.getId()).orElseThrow();
            // Transition PROCESSING -> SUCCESS -> REVERSED so every posted ledger leg maps to a finalized/reversed tx.
            original.markSuccess(now);
            original.markReversed(now);
            transactionRepository.save(original);

            Transaction reversal = new Transaction(
                    UUID.randomUUID(),
                    referenceGenerator.generate(),
                    TransactionType.REVERSAL,
                    amount,
                    null,
                    lockedWallet.getId(),
                    original.getId(),
                    null,
                    "Auto-reversal: " + payoutResult.failureReason(),
                    userId,
                    now
            );
            reversal.markProcessing(now);
            reversal.markSuccess(now);
            transactionRepository.save(reversal);

            LedgerAccount clearingAccount = ledgerAccountService.getClearingAccount(LedgerAccountService.SYS_WITHDRAWAL_CLEARING);
            LedgerAccount walletAccount = ledgerAccountService.getByWalletId(lockedWallet.getId());
            ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(reversal.getId(), List.of(
                    new LedgerLine(clearingAccount.getId(), EntryType.DEBIT, amount, "INR", null, "Withdrawal reversal clearing"),
                    new LedgerLine(walletAccount.getId(), EntryType.CREDIT, amount, "INR", lockedWallet.getBalance(), "Withdrawal auto-reversal to " + lockedWallet.getWalletCode())
            )));
            });
            return null;
        });

        throw new LedgerXException(
                ErrorCode.GATEWAY_DECLINED,
                payoutResult.failureReason() + " Funds have been automatically reversed.",
                Map.of("transactionReference", initiated.getReference())
        );
    }

    private String maskDestination(String destination) {
        String trimmed = destination.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "****" + trimmed.substring(trimmed.length() - 4);
    }

    private String buildDescription(String note, String maskedDest) {
        if (note == null || note.isBlank()) {
            return "Withdrawal to " + maskedDest;
        }
        return note.trim() + " (" + maskedDest + ")";
    }
}
