package com.ledgerx.payment.dto;

import com.ledgerx.payment.entity.PaymentRequestStatus;
import com.ledgerx.payment.entity.PaymentRequestUsageMode;

import java.time.Instant;

public record PaymentRequestViewDto(
        String requestCode,
        String merchantCode,
        String merchantBusinessName,
        String qrToken,
        String amount,
        PaymentRequestUsageMode usageMode,
        PaymentRequestStatus status,
        String description,
        Instant expiresAt,
        Instant createdAt
) {
}
