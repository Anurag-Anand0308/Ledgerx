package com.ledgerx.payment.dto;

import com.ledgerx.payment.entity.MerchantApprovalStatus;

import java.time.Instant;

public record MerchantDto(
        String merchantCode,
        String businessName,
        String businessCategory,
        MerchantApprovalStatus approvalStatus,
        Instant approvedAt,
        Instant createdAt
) {
}
