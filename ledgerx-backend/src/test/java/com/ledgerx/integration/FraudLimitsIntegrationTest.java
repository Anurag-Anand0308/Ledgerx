package com.ledgerx.integration;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.support.FinancialInvariantVerifier;
import com.ledgerx.transaction.dto.DepositRequest;
import com.ledgerx.transaction.dto.TransferRequest;
import com.ledgerx.transaction.gateway.GatewayOutcomeHint;
import com.ledgerx.transaction.service.DepositService;
import com.ledgerx.transaction.service.TransferService;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class FraudLimitsIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private UserService userService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    @Test
    void enforcesMinMaxAndRolling24hOutgoingLimits() {
        User alice = userService.createUser("Alice Lim", "alice.lim@example.com", "9876544101", "hash", UserRole.CUSTOMER);
        User bob = userService.createUser("Bob Lim", "bob.lim@example.com", "9876544102", "hash", UserRole.CUSTOMER);
        walletService.createWalletForUser(alice.getId());
        WalletDto bobWallet = walletService.createWalletForUser(bob.getId());

        // Deposit below min (₹0.50 < ₹1.00) and above max (₹50,001 > ₹50,000) blocked
        assertThatThrownBy(() -> depositService.deposit(
                alice.getId(), new DepositRequest(new BigDecimal("0.50"), "too low"), GatewayOutcomeHint.SUCCESS
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        assertThatThrownBy(() -> depositService.deposit(
                alice.getId(), new DepositRequest(new BigDecimal("50000.01"), "too high"), GatewayOutcomeHint.SUCCESS
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        // Fund Alice with ₹150,000 in 3 valid deposits (deposits are NOT counted against outgoing cap!)
        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("50000.00"), "d1"), GatewayOutcomeHint.SUCCESS);
        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("50000.00"), "d2"), GatewayOutcomeHint.SUCCESS);
        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("50000.00"), "d3"), GatewayOutcomeHint.SUCCESS);

        // Two ₹50,000 transfers hit the exact ₹100,000 rolling 24h cap
        var tx1 = transferService.transfer(alice.getId(), new TransferRequest(bobWallet.walletCode(), new BigDecimal("50000.00"), "t1"));
        transferService.transfer(alice.getId(), new TransferRequest(bobWallet.walletCode(), new BigDecimal("50000.00"), "t2"));

        // Next ₹1.00 transfer is blocked by rolling 24h cap
        assertThatThrownBy(() -> transferService.transfer(
                alice.getId(), new TransferRequest(bobWallet.walletCode(), new BigDecimal("1.00"), "over cap")
        )).isInstanceOf(LedgerXException.class).extracting("errorCode").isEqualTo(ErrorCode.LIMIT_EXCEEDED);

        // Once tx1 ages past 24 hours (25h ago), it drops out of the rolling window -> transfer now succeeds!
        jdbcTemplate.update(
                "UPDATE transactions SET created_at = now() - interval '25 hours' WHERE reference = ?",
                tx1.reference()
        );
        transferService.transfer(alice.getId(), new TransferRequest(bobWallet.walletCode(), new BigDecimal("1000.00"), "window freed"));

        invariantVerifier.assertAllInvariantsHold();
    }
}
