package com.ledgerx.transaction.gateway;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class MockBankPaymentGateway implements SimulatedPaymentGateway {

    public static final String PROVIDER = "MOCK_BANK_GW";

    @Override
    public GatewayResult chargeDeposit(String transactionReference, BigDecimal amount, GatewayOutcomeHint hint) {
        return simulate(transactionReference, "DEP", hint);
    }

    @Override
    public GatewayResult payoutWithdrawal(
            String transactionReference,
            BigDecimal amount,
            String maskedDestination,
            GatewayOutcomeHint hint
    ) {
        return simulate(transactionReference, "WDR", hint);
    }

    private GatewayResult simulate(String reference, String kind, GatewayOutcomeHint hint) {
        GatewayOutcomeHint effective = hint == null ? GatewayOutcomeHint.SUCCESS : hint;
        return switch (effective) {
            case SUCCESS -> GatewayResult.approved(PROVIDER, "MOCK-" + kind + "-" + reference);
            case DECLINED -> GatewayResult.declined(PROVIDER, "GATEWAY_DECLINED", "Simulated bank declined the request.");
            case TIMEOUT -> GatewayResult.declined(PROVIDER, "GATEWAY_TIMEOUT", "Simulated bank gateway timed out.");
        };
    }
}
