package com.ledgerx.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "merchants")
public class Merchant {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "merchant_code", nullable = false, unique = true, length = 32, updatable = false)
    private String merchantCode;

    @Column(name = "user_id", nullable = false, unique = true, updatable = false)
    private UUID userId;

    @Column(name = "business_name", nullable = false, length = 160)
    private String businessName;

    @Column(name = "business_category", nullable = false, length = 64)
    private String businessCategory;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 24)
    private MerchantApprovalStatus approvalStatus;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Merchant() {
        // JPA
    }

    public Merchant(
            UUID id,
            String merchantCode,
            UUID userId,
            String businessName,
            String businessCategory,
            Instant now
    ) {
        this.id = id;
        this.merchantCode = merchantCode;
        this.userId = userId;
        this.businessName = businessName;
        this.businessCategory = businessCategory;
        this.approvalStatus = MerchantApprovalStatus.PENDING_APPROVAL;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void approve(UUID adminUserId, Instant now) {
        this.approvalStatus = MerchantApprovalStatus.ACTIVE;
        this.approvedByUserId = adminUserId;
        this.approvedAt = now;
        this.updatedAt = now;
    }

    public void suspend(Instant now) {
        this.approvalStatus = MerchantApprovalStatus.SUSPENDED;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getMerchantCode() {
        return merchantCode;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getBusinessName() {
        return businessName;
    }

    public String getBusinessCategory() {
        return businessCategory;
    }

    public MerchantApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public UUID getApprovedByUserId() {
        return approvedByUserId;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
