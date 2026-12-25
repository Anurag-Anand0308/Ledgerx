package com.ledgerx.user.dto;

import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.entity.UserStatus;

import java.time.Instant;
import java.util.UUID;

public record UserProfileDto(
        UUID userId,
        String fullName,
        String email,
        String mobileNumber,
        UserRole role,
        UserStatus status,
        Instant createdAt
) {
}
