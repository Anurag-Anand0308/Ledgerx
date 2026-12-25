package com.ledgerx.transaction.gateway;

import java.math.BigDecimal;

public interface SimulatedPaymentGateway {

    GatewayResult chargeDeposit(String transactionReference, BigDecimal amount, GatewayOutcomeHint hint);

    GatewayResult payoutWithdrawal(
            String transactionReference,
            BigDecimal amount,
            String maskedDestination,
            GatewayOutcomeHint hint
    );
}
