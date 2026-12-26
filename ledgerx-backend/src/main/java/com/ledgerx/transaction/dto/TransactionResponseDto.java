package com.ledgerx.transaction.dto;

import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;

import java.time.Instant;

public record TransactionResponseDto(
        String reference,
        TransactionType type,
        TransactionStatus status,
        String amount,
        String currency,
        String sourceWalletCode,
        String targetWalletCode,
        String description,
        String balanceAfter,
        String externalReference,
        String failureCode,
        Instant createdAt,
        Instant completedAt,
        String sourceDisplayName,
        String targetDisplayName
) {
    public TransactionResponseDto(
            String reference,
            TransactionType type,
            TransactionStatus status,
            String amount,
            String currency,
            String sourceWalletCode,
            String targetWalletCode,
            String description,
            String balanceAfter,
            String externalReference,
            String failureCode,
            Instant createdAt,
            Instant completedAt
    ) {
        this(
                reference, type, status, amount, currency,
                sourceWalletCode, targetWalletCode, description,
                balanceAfter, externalReference, failureCode,
                createdAt, completedAt, null, null
        );
    }
}
