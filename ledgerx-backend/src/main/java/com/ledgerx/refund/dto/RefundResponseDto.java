package com.ledgerx.refund.dto;

import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;

import java.time.Instant;

public record RefundResponseDto(
        String reference,
        String originalTransactionReference,
        TransactionType type,
        TransactionStatus status,
        String refundAmount,
        String totalRefundedAmount,
        String originalAmount,
        String remainingRefundableAmount,
        Instant createdAt
) {
}
