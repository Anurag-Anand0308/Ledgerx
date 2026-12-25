package com.ledgerx.transaction.entity;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "reference", nullable = false, unique = true, length = 40, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32, updatable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private TransactionStatus status;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "refunded_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal refundedAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "source_wallet_id", updatable = false)
    private UUID sourceWalletId;

    @Column(name = "target_wallet_id", updatable = false)
    private UUID targetWalletId;

    @Column(name = "parent_transaction_id", updatable = false)
    private UUID parentTransactionId;

    @Column(name = "payment_request_id", updatable = false)
    private UUID paymentRequestId;

    @Column(name = "external_provider", length = 40)
    private String externalProvider;

    @Column(name = "external_reference", length = 100)
    private String externalReference;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "initiated_by_user_id", nullable = false, updatable = false)
    private UUID initiatedByUserId;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Transaction() {
        // JPA
    }

    public Transaction(
            UUID id,
            String reference,
            TransactionType type,
            BigDecimal amount,
            UUID sourceWalletId,
            UUID targetWalletId,
            UUID parentTransactionId,
            UUID paymentRequestId,
            String description,
            UUID initiatedByUserId,
            Instant now
    ) {
        this.id = id;
        this.reference = reference;
        this.type = type;
        this.status = TransactionStatus.INITIATED;
        this.amount = MoneyUtils.requirePositiveInr(amount);
        this.refundedAmount = MoneyUtils.ZERO;
        this.currency = "INR";
        this.sourceWalletId = sourceWalletId;
        this.targetWalletId = targetWalletId;
        this.parentTransactionId = parentTransactionId;
        this.paymentRequestId = paymentRequestId;
        this.description = description;
        this.initiatedByUserId = initiatedByUserId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void transitionTo(TransactionStatus next, Instant now) {
        if (!this.status.canTransitionTo(next)) {
            throw new LedgerXException(
                    ErrorCode.INVALID_TRANSACTION_STATE,
                    "Illegal transaction state transition: %s -> %s".formatted(this.status, next)
            );
        }
        this.status = next;
        this.updatedAt = now;
        if (next == TransactionStatus.SUCCESS || next == TransactionStatus.FAILED || next == TransactionStatus.REVERSED) {
            this.completedAt = now;
        }
    }

    public void markProcessing(Instant now) {
        transitionTo(TransactionStatus.PROCESSING, now);
    }

    public void markPendingReview(Instant now) {
        transitionTo(TransactionStatus.PENDING_REVIEW, now);
    }

    public void markSuccess(Instant now) {
        transitionTo(TransactionStatus.SUCCESS, now);
    }

    public void markFailed(String failureCode, String failureReason, Instant now) {
        transitionTo(TransactionStatus.FAILED, now);
        this.failureCode = truncate(failureCode, 64);
        this.failureReason = truncate(failureReason, 255);
    }

    public void markReversed(Instant now) {
        transitionTo(TransactionStatus.REVERSED, now);
    }

    public void recordExternalDetails(String provider, String externalReference, Instant now) {
        this.externalProvider = truncate(provider, 40);
        this.externalReference = truncate(externalReference, 100);
        this.updatedAt = now;
    }

    public void recordRefund(BigDecimal refundAmount, Instant now) {
        if (this.status != TransactionStatus.SUCCESS) {
            throw new LedgerXException(
                    ErrorCode.INVALID_TRANSACTION_STATE,
                    "Only SUCCESS transactions can be refunded."
            );
        }
        BigDecimal normalized = MoneyUtils.requirePositiveInr(refundAmount);
        BigDecimal updatedTotal = this.refundedAmount.add(normalized);
        if (updatedTotal.compareTo(this.amount) > 0) {
            throw new LedgerXException(
                    ErrorCode.REFUND_LIMIT_EXCEEDED,
                    "Cumulative refunds cannot exceed the original transaction amount."
            );
        }
        this.refundedAmount = updatedTotal;
        this.updatedAt = now;
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    public UUID getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public TransactionType getType() {
        return type;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public UUID getSourceWalletId() {
        return sourceWalletId;
    }

    public UUID getTargetWalletId() {
        return targetWalletId;
    }

    public UUID getParentTransactionId() {
        return parentTransactionId;
    }

    public UUID getPaymentRequestId() {
        return paymentRequestId;
    }

    public String getExternalProvider() {
        return externalProvider;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public String getDescription() {
        return description;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public UUID getInitiatedByUserId() {
        return initiatedByUserId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
