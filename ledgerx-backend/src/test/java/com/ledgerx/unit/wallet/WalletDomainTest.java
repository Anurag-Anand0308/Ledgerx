package com.ledgerx.unit.wallet;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.wallet.entity.Wallet;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WalletDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");

    @Test
    void creditAndDebitMaintainExactBalanceAndRejectInsufficientFunds() {
        Wallet wallet = new Wallet(UUID.randomUUID(), "LDX-W-TEST000001", UUID.randomUUID(), NOW);
        wallet.credit(new BigDecimal("500"), NOW);
        assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("500.00"));

        wallet.debit(new BigDecimal("199.75"), NOW);
        assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("300.25"));

        assertThatThrownBy(() -> wallet.debit(new BigDecimal("300.26"), NOW))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);

        assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("300.25"));
    }

    @Test
    void frozenWalletBlocksOutgoingButAllowsRefunds() {
        Wallet wallet = new Wallet(UUID.randomUUID(), "LDX-W-TEST000002", UUID.randomUUID(), NOW);
        wallet.freeze("Suspicious activity", NOW);

        assertThatThrownBy(wallet::requireActive)
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.WALLET_FROZEN);

        // Per ADR-008: incoming refunds are still allowed into FROZEN wallets
        wallet.requireCanReceiveRefund();
    }
}
