package com.ledgerx.auth.service;

/**
 * Port for delivering single-use password reset tokens out-of-band.
 * Implementations must never leak raw tokens in production logs (Constraint #14).
 */
public interface PasswordResetDeliveryPort {
    void sendResetToken(String recipientEmail, String rawResetToken);
}
