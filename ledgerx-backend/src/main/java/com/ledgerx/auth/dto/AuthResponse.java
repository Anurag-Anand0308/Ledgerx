package com.ledgerx.auth.dto;

import com.ledgerx.user.entity.UserRole;

import java.util.UUID;

public record AuthResponse(
        UUID userId,
        String fullName,
        String email,
        UserRole role,
        String walletCode,
        String accessToken,
        long expiresInSeconds
) {
}
