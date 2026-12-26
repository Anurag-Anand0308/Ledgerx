package com.ledgerx.payment.service;

import com.ledgerx.auth.service.TokenCrypto;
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
import com.ledgerx.payment.dto.CreatePaymentRequestDto;
import com.ledgerx.payment.dto.PayMerchantRequest;
import com.ledgerx.payment.dto.PaymentRequestViewDto;
import com.ledgerx.payment.entity.Merchant;
import com.ledgerx.payment.entity.MerchantApprovalStatus;
import com.ledgerx.payment.entity.PaymentRequest;
import com.ledgerx.payment.entity.PaymentRequestStatus;
import com.ledgerx.payment.entity.PaymentRequestUsageMode;
import com.ledgerx.payment.repository.MerchantRepository;
import com.ledgerx.payment.repository.PaymentRequestRepository;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.transaction.service.TransactionRecordService;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.service.WalletMutationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private static final int DEFAULT_EXPIRY_MINUTES = 1440;
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private final SecureRandom secureRandom = new SecureRandom();

    private final MerchantService merchantService;
    private final MerchantRepository merchantRepository;
    private final PaymentRequestRepository paymentRequestRepository;
    private final WalletMutationService walletMutationService;
    private final LedgerAccountService ledgerAccountService;
    private final LedgerPostingService ledgerPostingService;
    private final TransactionRecordService transactionRecordService;
    private final TransactionRepository transactionRepository;
    private final FraudEvaluationService fraudEvaluationService;
    private final TransactionTemplate transactionTemplate;
    private final DeadlockRetryExecutor deadlockRetryExecutor;
    private final OutboxEventService outboxEventService;
    private final Clock clock;

    public PaymentService(
            MerchantService merchantService,
            MerchantRepository merchantRepository,
            PaymentRequestRepository paymentRequestRepository,
            WalletMutationService walletMutationService,
            LedgerAccountService ledgerAccountService,
            LedgerPostingService ledgerPostingService,
            TransactionRecordService transactionRecordService,
            TransactionRepository transactionRepository,
            FraudEvaluationService fraudEvaluationService,
            TransactionTemplate transactionTemplate,
            DeadlockRetryExecutor deadlockRetryExecutor,
            OutboxEventService outboxEventService,
            Clock clock
    ) {
        this.merchantService = merchantService;
        this.merchantRepository = merchantRepository;
        this.paymentRequestRepository = paymentRequestRepository;
        this.walletMutationService = walletMutationService;
        this.ledgerAccountService = ledgerAccountService;
        this.ledgerPostingService = ledgerPostingService;
        this.transactionRecordService = transactionRecordService;
        this.transactionRepository = transactionRepository;
        this.fraudEvaluationService = fraudEvaluationService;
        this.transactionTemplate = transactionTemplate;
        this.deadlockRetryExecutor = deadlockRetryExecutor;
        this.outboxEventService = outboxEventService;
        this.clock = clock;
    }

    @Transactional
    public PaymentRequestViewDto createPaymentRequest(UUID merchantUserId, CreatePaymentRequestDto dto) {
        Merchant merchant = merchantService.requireActiveMerchantByUserId(merchantUserId);
        if (dto.usageMode() == PaymentRequestUsageMode.SINGLE_USE && dto.amount() == null) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Fixed amount is required for SINGLE_USE payment requests.");
        }

        BigDecimal normalizedAmount = dto.amount() == null ? null : MoneyUtils.requirePositiveInr(dto.amount());
        int expiryMinutes = dto.expiresInMinutes() == null ? DEFAULT_EXPIRY_MINUTES : dto.expiresInMinutes();
        Instant now = Instant.now(clock);

        PaymentRequest pr = paymentRequestRepository.save(new PaymentRequest(
                UUID.randomUUID(),
                generateRequestCode(),
                merchant.getId(),
                TokenCrypto.generateOpaqueToken(),
                normalizedAmount,
                dto.usageMode(),
                dto.description() == null ? null : dto.description().trim(),
                now.plus(Duration.ofMinutes(expiryMinutes)),
                now
        ));
        return toViewDto(pr, merchant);
    }

    @Transactional(readOnly = true)
    public List<PaymentRequestViewDto> listMyPaymentRequests(UUID merchantUserId) {
        Merchant merchant = merchantRepository.findByUserId(merchantUserId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant profile not found."));
        return paymentRequestRepository.findAllByMerchantIdOrderByCreatedAtDesc(merchant.getId()).stream()
                .map(pr -> toViewDto(pr, merchant))
                .toList();
    }

    @Transactional
    public PaymentRequestViewDto cancelPaymentRequest(UUID merchantUserId, String requestCode) {
        Merchant merchant = merchantRepository.findByUserId(merchantUserId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant profile not found."));
        PaymentRequest pr = paymentRequestRepository.findByRequestCode(requestCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found."));
        if (!pr.getMerchantId().equals(merchant.getId())) {
            throw new LedgerXException(ErrorCode.FORBIDDEN, "You do not own this payment request.");
        }
        if (pr.getStatus() != PaymentRequestStatus.PENDING) {
            throw new LedgerXException(ErrorCode.INVALID_TRANSACTION_STATE, "Only PENDING payment requests can be cancelled.");
        }
        pr.cancel(Instant.now(clock));
        return toViewDto(pr, merchant);
    }

    @Transactional(readOnly = true)
    public PaymentRequestViewDto resolveQrToken(String qrToken) {
        PaymentRequest pr = paymentRequestRepository.findByQrToken(qrToken.trim())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found."));
        if (pr.isExpired(Instant.now(clock))) {
            throw new LedgerXException(ErrorCode.PAYMENT_REQUEST_EXPIRED, "This QR payment request has expired.");
        }
        Merchant merchant = merchantRepository.findById(pr.getMerchantId())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant not found."));
        return toViewDto(pr, merchant);
    }

    public TransactionResponseDto payByQrToken(UUID customerUserId, PayMerchantRequest request) {
        BigDecimal requestedAmount = MoneyUtils.requirePositiveInr(request.amount());
        PaymentRequest preview = paymentRequestRepository.findByQrToken(request.qrToken().trim())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found."));
        Merchant merchant = merchantRepository.findById(preview.getMerchantId())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant not found."));

        Wallet customerPreview = walletMutationService.getReadOnlyByUserId(customerUserId);
        Wallet merchantPreview = walletMutationService.getReadOnlyByUserId(merchant.getUserId());

        Transaction initiated = transactionRecordService.createInitiated(
                TransactionType.MERCHANT_PAYMENT,
                requestedAmount,
                customerPreview.getId(),
                merchantPreview.getId(),
                null,
                preview.getId(),
                request.description() == null || request.description().isBlank()
                        ? "Payment to " + merchant.getBusinessName()
                        : request.description().trim(),
                customerUserId
        );

        try {
            return deadlockRetryExecutor.executeWithRetry(() -> transactionTemplate.execute(status -> {
                Instant now = Instant.now(clock);
                // Lock payment request row FIRST to prevent two customers paying one SINGLE_USE QR simultaneously!
                PaymentRequest pr = paymentRequestRepository.findByQrTokenForUpdate(request.qrToken().trim())
                        .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Payment request not found."));
                if (pr.isExpired(now)) {
                    throw new LedgerXException(ErrorCode.PAYMENT_REQUEST_EXPIRED, "This QR payment request has expired.");
                }
                if (pr.getStatus() != PaymentRequestStatus.PENDING) {
                    throw new LedgerXException(ErrorCode.INVALID_TRANSACTION_STATE, "Payment request is no longer payable.");
                }
                if (merchant.getApprovalStatus() != MerchantApprovalStatus.ACTIVE) {
                    throw new LedgerXException(ErrorCode.FORBIDDEN, "Merchant is currently unavailable to accept payments.");
                }
                if (pr.getAmount() != null && pr.getAmount().compareTo(requestedAmount) != 0) {
                    throw new LedgerXException(
                            ErrorCode.VALIDATION_FAILED,
                            "Payment amount must match the merchant request amount of INR " + MoneyUtils.format(pr.getAmount()) + "."
                    );
                }

                Map<UUID, Wallet> locked = walletMutationService.lockWalletsInCanonicalOrder(
                        customerPreview.getId(),
                        merchantPreview.getId()
                );
                Wallet customerWallet = locked.get(customerPreview.getId());
                Wallet merchantWallet = locked.get(merchantPreview.getId());
                customerWallet.requireActive();
                merchantWallet.requireActive();

                BigDecimal rolling24h = transactionRepository.sumOutgoingAmountSince(
                        customerUserId, now.minus(Duration.ofHours(24))
                );
                fraudEvaluationService.evaluateAndEnforceHardBlocks(new FraudCheckContext(
                        customerUserId, TransactionType.MERCHANT_PAYMENT.name(), requestedAmount, true, rolling24h, 0
                ));

                customerWallet.debit(requestedAmount, now);
                merchantWallet.credit(requestedAmount, now);
                pr.markPaidIfSingleUse(now);

                Transaction tx = transactionRepository.findById(initiated.getId()).orElseThrow();
                tx.markProcessing(now);
                tx.markSuccess(now);
                transactionRepository.save(tx);

                LedgerAccount custAcc = ledgerAccountService.getByWalletId(customerWallet.getId());
                LedgerAccount merchAcc = ledgerAccountService.getByWalletId(merchantWallet.getId());
                ledgerPostingService.postDoubleEntry(new LedgerPostingCommand(tx.getId(), List.of(
                        new LedgerLine(custAcc.getId(), EntryType.DEBIT, requestedAmount, "INR", customerWallet.getBalance(),
                                "Merchant payment to " + merchant.getMerchantCode()),
                        new LedgerLine(merchAcc.getId(), EntryType.CREDIT, requestedAmount, "INR", merchantWallet.getBalance(),
                                "Merchant receipt from " + customerWallet.getWalletCode())
                )));

                Map<UUID, String> names = walletMutationService.getWalletDisplayNamesByIds(List.of(customerWallet.getId()));
                String customerName = names.getOrDefault(customerWallet.getId(), customerWallet.getWalletCode());

                outboxEventService.enqueueTransactionEvent(
                        "TRANSACTION",
                        tx.getId(),
                        "MERCHANT_PAYMENT_COMPLETED",
                        "PAYMENT",
                        tx.getReference(),
                        List.of(
                                new FinancialEventPayload.NotificationTarget(
                                        customerUserId,
                                        "Payment Sent",
                                        "Paid INR " + MoneyUtils.format(requestedAmount) + " to " + merchant.getBusinessName() + " (Ref: " + tx.getReference() + ")."
                                ),
                                new FinancialEventPayload.NotificationTarget(
                                        merchant.getUserId(),
                                        "Payment Received",
                                        "Received INR " + MoneyUtils.format(requestedAmount) + " from " + customerName + " (Ref: " + tx.getReference() + ")."
                                )
                        )
                );

                return new TransactionResponseDto(
                        tx.getReference(),
                        tx.getType(),
                        tx.getStatus(),
                        MoneyUtils.format(tx.getAmount()),
                        tx.getCurrency(),
                        customerWallet.getWalletCode(),
                        merchantWallet.getWalletCode(),
                        tx.getDescription(),
                        MoneyUtils.format(customerWallet.getBalance()),
                        null,
                        null,
                        tx.getCreatedAt(),
                        tx.getCompletedAt(),
                        customerName,
                        merchant.getBusinessName()
                );
            }));
        } catch (LedgerXException ex) {
            transactionRecordService.markFailed(initiated.getId(), ex.getErrorCode().name(), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            transactionRecordService.markFailed(initiated.getId(), ErrorCode.INTERNAL_ERROR.name(), "Merchant payment failed.");
            throw ex;
        }
    }

    private PaymentRequestViewDto toViewDto(PaymentRequest pr, Merchant merchant) {
        return new PaymentRequestViewDto(
                pr.getRequestCode(),
                merchant.getMerchantCode(),
                merchant.getBusinessName(),
                pr.getQrToken(),
                MoneyUtils.format(pr.getAmount()),
                pr.getUsageMode(),
                pr.getStatus(),
                pr.getDescription(),
                pr.getExpiresAt(),
                pr.getCreatedAt()
        );
    }

    private String generateRequestCode() {
        StringBuilder sb = new StringBuilder("LDX-PR-");
        for (int i = 0; i < 10; i++) {
            sb.append(ALPHABET[secureRandom.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
