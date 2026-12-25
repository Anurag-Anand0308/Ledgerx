package com.ledgerx.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_requests")
public class PaymentRequest {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "request_code", nullable = false, unique = true, length = 40, updatable = false)
    private String requestCode;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private UUID merchantId;

    @Column(name = "qr_token", nullable = false, unique = true, length = 64, updatable = false)
    private String qrToken;

    @Column(name = "amount", precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "usage_mode", nullable = false, length = 16, updatable = false)
    private PaymentRequestUsageMode usageMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentRequestStatus status;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PaymentRequest() {
        // JPA
    }

    public PaymentRequest(
            UUID id,
            String requestCode,
            UUID merchantId,
            String qrToken,
            BigDecimal amount,
            PaymentRequestUsageMode usageMode,
            String description,
            Instant expiresAt,
            Instant now
    ) {
        this.id = id;
        this.requestCode = requestCode;
        this.merchantId = merchantId;
        this.qrToken = qrToken;
        this.amount = amount;
        this.usageMode = usageMode;
        this.status = PaymentRequestStatus.PENDING;
        this.description = description;
        this.expiresAt = expiresAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isExpired(Instant now) {
        return !this.expiresAt.isAfter(now);
    }

    public void markPaidIfSingleUse(Instant now) {
        if (this.usageMode == PaymentRequestUsageMode.SINGLE_USE) {
            this.status = PaymentRequestStatus.PAID;
            this.updatedAt = now;
        }
    }

    public void cancel(Instant now) {
        this.status = PaymentRequestStatus.CANCELLED;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getRequestCode() {
        return requestCode;
    }

    public UUID getMerchantId() {
        return merchantId;
    }

    public String getQrToken() {
        return qrToken;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentRequestUsageMode getUsageMode() {
        return usageMode;
    }

    public PaymentRequestStatus getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
