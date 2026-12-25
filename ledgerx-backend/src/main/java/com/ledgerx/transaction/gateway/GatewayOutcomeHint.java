package com.ledgerx.transaction.gateway;

public enum GatewayOutcomeHint {
    SUCCESS,
    DECLINED,
    TIMEOUT;

    public static GatewayOutcomeHint parseOrDefault(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return SUCCESS;
        }
        try {
            return GatewayOutcomeHint.valueOf(rawHeader.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return SUCCESS;
        }
    }
}
