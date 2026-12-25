package com.ledgerx.user.dto;

/**
 * Masked lookup result preventing PII enumeration on P2P recipient search (API Spec §2).
 */
public record RecipientLookupDto(
        String walletCode,
        String maskedName
) {
}
