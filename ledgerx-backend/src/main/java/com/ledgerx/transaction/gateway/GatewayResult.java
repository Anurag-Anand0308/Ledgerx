package com.ledgerx.transaction.gateway;

public record GatewayResult(
        boolean success,
        String provider,
        String externalReference,
        String failureCode,
        String failureReason
) {
    public static GatewayResult approved(String provider, String externalReference) {
        return new GatewayResult(true, provider, externalReference, null, null);
    }

    public static GatewayResult declined(String provider, String failureCode, String failureReason) {
        return new GatewayResult(false, provider, null, failureCode, failureReason);
    }
}
