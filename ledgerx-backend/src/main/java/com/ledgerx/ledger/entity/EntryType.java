package com.ledgerx.ledger.entity;

/**
 * Platform liability accounting model (ADR-003):
 * For USER_WALLET / MERCHANT_WALLET accounts: CREDIT increases balance, DEBIT decreases balance.
 */
public enum EntryType {
    DEBIT,
    CREDIT
}
