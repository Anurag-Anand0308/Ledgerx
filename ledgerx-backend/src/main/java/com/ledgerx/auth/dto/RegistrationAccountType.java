package com.ledgerx.auth.dto;

/**
 * Self-registration explicitly excludes ADMIN (bootstrapped only via env config per ADR-008).
 */
public enum RegistrationAccountType {
    CUSTOMER,
    MERCHANT
}
