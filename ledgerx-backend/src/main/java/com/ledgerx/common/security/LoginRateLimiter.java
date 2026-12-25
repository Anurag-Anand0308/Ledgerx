package com.ledgerx.common.security;

public interface LoginRateLimiter {
    void checkAllowed(String email);
}
