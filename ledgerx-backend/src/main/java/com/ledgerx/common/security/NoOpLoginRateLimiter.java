package com.ledgerx.common.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledgerx.redis.enabled", havingValue = "false", matchIfMissing = true)
public class NoOpLoginRateLimiter implements LoginRateLimiter {

    @Override
    public void checkAllowed(String email) {
        // PostgreSQL-backed failed-login lockout remains active as authoritative defense.
    }
}
