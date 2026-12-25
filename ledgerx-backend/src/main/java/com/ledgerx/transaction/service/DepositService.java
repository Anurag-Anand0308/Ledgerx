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
import com.ledgerx.transaction.dto.DepositRequest;
import com.ledgerx.transaction.dto.TransactionResponseDto;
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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DepositService {

    private final WalletMutationService walletMutationService;
    private final LedgerAccountService ledgerAccountService;
    private final LedgerPostingService ledgerPostingService;
    private final TransactionRecordService transactionRecordService;
    private final TransactionRepository transactionRepository;
    private final SimulatedPaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final DeadlockRetryExecutor deadlockRetryExecutor;
    private final FraudEvaluationService fraudEvaluationService;
    private final OutboxEventService outboxEventService;
    private final Clock clock;

    public DepositService(
            WalletMutationService walletMutationService,
            LedgerAccountService ledgerAccountService,
            LedgerPostingService ledgerPostingService,
            TransactionRecordService transactionRecordService,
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
        this.transactionRepository = transactionRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = transactionTemplate;
        this.deadlockRetryExecutor = deadlockRetryExecutor;
        this.fraudEvaluationService = fraudEvaluationService;
        this.outboxEventService = outboxEventService;
        this.clock = clock;
    }

    public TransactionResponseDto deposit(UUID userId, DepositRequest request, GatewayOutcomeHint mockHint) {
        BigDecimal amount = MoneyUtils.requirePositiveInr(request.amount());
        Wallet previewWallet = walletMutationService.getReadOnlyByUserId(userId);
        previewWallet.requireActive();

        // Enforce single-tx min/max limits BEFORE calling simulated gateway.
        fraudEvaluationService.evaluateAndEnforceHardBlocks(new FraudCheckContext(
                userId, TransactionType.DEPOSIT.name(), amount, false, MoneyUtils.ZERO, 0
        ));

        // Step 1: Persist INITIATED independently so failures always leave an audit trail.
        Transaction initiated = transactionRecordService.createInitiated(
                TransactionType.DEPOSIT,
                amount,
                null,
                previewWallet.getId(),
                null,
                null,
                sanitizeNote(request.description()),
                userId
        );

        // Step 2: Invoke external/simulated gateway OUTSIDE any DB row lock!
        GatewayResult gatewayResult = paymentGateway.chargeDeposit(initiated.getReference(), amount, mockHint);
        if (!gatewayResult.success()) {
            transactionRecordService.markFailed(
                    initiated.getId(),
                    gatewayResult.failureCode(),
                    gatewayResult.failureReason()
            );
            throw new LedgerXException(
                    ErrorCode.GATEWAY_DECLINED,
                    gatewayResult.failureReason(),
                    Map.of("transactionReference", initiated.getReference())
            );
        }

        // Step 3: Atomically lock wallet, re-check ACTIVE (TOCTOU guard), credit, and post double-entry ledger.
        try {
            return deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
                Instant now = Instant.now(clock);
                Wallet lockedWallet = walletMutationService.lockWallet(previewWallet.getId());
                lockedWallet.requireActive();
                lockedWallet.credit(amount, now);

                Transaction tx = transactionRepository.findById(initiated.getId())
                        .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
                tx.markProcessing(now);
                tx.recordExternalDetails(gatewayResult.provider(), gatewayResult.externalReference(), now);
                tx.markSuccess(now);
                transactionRepository.save(tx);

                LedgerAccount clearingAccount = ledgerAccountService.getClearingAccount(LedgerAccountService.SYS_DEPOSIT_CLEARING);
                LedgerAccount walletAccount = ledgerAccountService.getByWalletId(lockedWallet.getId());

                ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(tx.getId(), List.of(
                        new LedgerLine(clearingAccount.getId(), EntryType.DEBIT, amount, "INR", null, "Simulated deposit clearing"),
                        new LedgerLine(walletAccount.getId(), EntryType.CREDIT, amount, "INR", lockedWallet.getBalance(), "Deposit to " + lockedWallet.getWalletCode())
                )));

                outboxEventService.enqueueTransactionEvent(
                        "TRANSACTION",
                        tx.getId(),
                        "DEPOSIT_COMPLETED",
                        "DEPOSIT",
                        tx.getReference(),
                        List.of(new FinancialEventPayload.NotificationTarget(
                                userId,
                                "Deposit Successful",
                                "INR " + MoneyUtils.format(amount) + " credited to " + lockedWallet.getWalletCode() + " (Ref: " + tx.getReference() + ")."
                        ))
                );

                return new TransactionResponseDto(
                        tx.getReference(),
                        tx.getType(),
                        tx.getStatus(),
                        MoneyUtils.format(tx.getAmount()),
                        tx.getCurrency(),
                        null,
                        lockedWallet.getWalletCode(),
                        tx.getDescription(),
                        MoneyUtils.format(lockedWallet.getBalance()),
                        tx.getExternalReference(),
                        null,
                        tx.getCreatedAt(),
                        tx.getCompletedAt()
                );
            }));
        } catch (LedgerXException ex) {
            transactionRecordService.markFailed(initiated.getId(), ex.getErrorCode().name(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            transactionRecordService.markFailed(initiated.getId(), ErrorCode.INTERNAL_ERROR.name(), "Deposit posting failed.");
            throw ex;
        }
    }

    private String sanitizeNote(String note) {
        if (note == null || note.isBlank()) {
            return "Simulated INR deposit";
        }
        return note.trim();
    }
}
