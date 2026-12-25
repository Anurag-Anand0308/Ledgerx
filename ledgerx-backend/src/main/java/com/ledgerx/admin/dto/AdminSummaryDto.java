package com.ledgerx.admin.dto;

public record AdminSummaryDto(
        long totalUsers,
        long totalWallets,
        long activeWallets,
        long frozenWallets,
        long totalTransactions,
        long succeededTransactions,
        long failedTransactions,
        long reversedTransactions,
        long pendingReviewTransactions,
        double successRatePercent,
        String totalSuccessVolumeInr,
        long openFraudAlerts
) {
}
