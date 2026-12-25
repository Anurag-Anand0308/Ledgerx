package com.ledgerx.transaction.entity;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit transaction lifecycle state machine matching LLD.md §2.
 */
public enum TransactionStatus {
    INITIATED,
    PROCESSING,
    PENDING_REVIEW,
    SUCCESS,
    FAILED,
    REVERSED;

    private static final Map<TransactionStatus, Set<TransactionStatus>> ALLOWED_TRANSITIONS =
            new EnumMap<>(TransactionStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(INITIATED, EnumSet.of(PROCESSING, PENDING_REVIEW, FAILED));
        ALLOWED_TRANSITIONS.put(PENDING_REVIEW, EnumSet.of(PROCESSING, FAILED));
        ALLOWED_TRANSITIONS.put(PROCESSING, EnumSet.of(SUCCESS, FAILED));
        ALLOWED_TRANSITIONS.put(SUCCESS, EnumSet.of(REVERSED));
        ALLOWED_TRANSITIONS.put(FAILED, EnumSet.noneOf(TransactionStatus.class));
        ALLOWED_TRANSITIONS.put(REVERSED, EnumSet.noneOf(TransactionStatus.class));
    }

    public boolean canTransitionTo(TransactionStatus next) {
        return next != null && ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(next);
    }

    public boolean isTerminal() {
        return this == FAILED || this == REVERSED;
    }
}
