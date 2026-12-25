package com.ledgerx.wallet.dto;

import com.ledgerx.wallet.entity.WalletStatus;

import java.time.Instant;

public record WalletDto(
        String walletCode,
        String currency,
        String balance,
        WalletStatus status,
        String frozenReason,
        Instant createdAt,
        Instant updatedAt
) {
}
