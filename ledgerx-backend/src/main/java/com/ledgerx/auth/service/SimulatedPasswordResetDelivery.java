package com.ledgerx.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Portfolio/local adapter that avoids real SMTP integration and never logs raw tokens.
 * Automated tests can inspect the latest token safely via an in-memory hook if needed.
 */
@Component
public class SimulatedPasswordResetDelivery implements PasswordResetDeliveryPort {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPasswordResetDelivery.class);
    private final Map<String, String> lastTokenByEmail = new ConcurrentHashMap<>();

    @Override
    public void sendResetToken(String recipientEmail, String rawResetToken) {
        lastTokenByEmail.put(recipientEmail, rawResetToken);
        log.info("Simulated password reset dispatch completed (token value redacted)");
    }

    public String getLastTokenForTesting(String email) {
        return lastTokenByEmail.get(email);
    }
}
