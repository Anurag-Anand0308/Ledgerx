package com.ledgerx.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "ledgerx.auth")
public record AuthProperties(
        String jwtSecret,
        String jwtIssuer,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration passwordResetTtl,
        boolean refreshCookieSecure,
        int bcryptStrength,
        int maxFailedLoginAttempts,
        Duration lockoutDuration,
        List<String> allowedOrigins,
        AdminBootstrap adminBootstrap
) {
    public record AdminBootstrap(
            boolean enabled,
            String email,
            String mobileNumber,
            String fullName,
            String password
    ) {
    }
}
