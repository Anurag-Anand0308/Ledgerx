package com.ledgerx.integration;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.security.JwtService;
import com.ledgerx.reconciliation.dto.ReconciliationRunDto;
import com.ledgerx.refund.dto.RefundRequest;
import com.ledgerx.refund.service.RefundService;
import com.ledgerx.support.FinancialInvariantVerifier;
import com.ledgerx.transaction.dto.DepositRequest;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.dto.TransferRequest;
import com.ledgerx.transaction.gateway.GatewayOutcomeHint;
import com.ledgerx.transaction.service.DepositService;
import com.ledgerx.transaction.service.TransferService;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.repository.WalletRepository;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RefundAndReconciliationIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private RefundService refundService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    @Test
    void concurrentPartialRefundsPreventOverRefundAndFrozenCustomerStillReceivesRefund() throws Exception {
        User customer = userService.createUser("Cust Ref", "cust.ref@example.com", "9876544201", "hash", UserRole.CUSTOMER);
        User merchant = userService.createUser("Merch Ref", "merch.ref@example.com", "9876544202", "hash", UserRole.MERCHANT);
        User admin = userService.createUser("Admin Ref", "admin.ref@example.com", "9876544203", "hash", UserRole.ADMIN);

        WalletDto custWallet = walletService.createWalletForUser(customer.getId());
        WalletDto merchWallet = walletService.createWalletForUser(merchant.getId());

        depositService.deposit(customer.getId(), new DepositRequest(new BigDecimal("1000.00"), "Seed"), GatewayOutcomeHint.SUCCESS);
        TransactionResponseDto payment = transferService.transfer(
                customer.getId(),
                new TransferRequest(merchWallet.walletCode(), new BigDecimal("1000.00"), "Order #1")
        );

        String adminToken = jwtService.issueAccessToken(admin.getId(), admin.getEmail(), UserRole.ADMIN);
        String custToken = jwtService.issueAccessToken(customer.getId(), customer.getEmail(), UserRole.CUSTOMER);

        // RBAC check: CUSTOMER cannot freeze wallets
        mockMvc.perform(post("/api/v1/admin/wallets/" + custWallet.walletCode() + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "hack" }
                                """))
                .andExpect(status().isForbidden());

        // Admin freezes CUSTOMER wallet — refunds MUST still succeed per ADR-008!
        mockMvc.perform(post("/api/v1/admin/wallets/" + custWallet.walletCode() + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Dispute review" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        // Fire 5 CONCURRENT partial refunds of ₹400.00 each on a ₹1,000.00 payment -> EXACT 2 succeed, 3 REFUND_LIMIT_EXCEEDED!
        int threads = 5;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger exceeded = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        refundService.issueRefund(
                                merchant.getId(),
                                UserRole.MERCHANT,
                                new RefundRequest(payment.reference(), new BigDecimal("400.00"), "Partial item return")
                        );
                        succeeded.incrementAndGet();
                    } catch (LedgerXException ex) {
                        if (ex.getErrorCode() == ErrorCode.REFUND_LIMIT_EXCEEDED) {
                            exceeded.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(exceeded.get()).isEqualTo(3);

        assertThat(walletRepository.findByWalletCode(custWallet.walletCode()).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("800.00"));
        assertThat(walletRepository.findByWalletCode(merchWallet.walletCode()).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("200.00"));

        // Clean reconciliation run returns MATCHED
        mockMvc.perform(post("/api/v1/admin/reconciliation/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.discrepanciesFound").value(0));

        // Full admin reversal on partially refunded tx is blocked!
        assertThatThrownBy(() -> refundService.reverseFullTransaction(admin.getId(), payment.reference(), "late"))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_TRANSACTION_STATE);

        // Now verify merchant INSUFFICIENT_FUNDS blocks refund (drain ₹150 so only ₹50 left, request ₹200 refund)
        jdbcTemplate.update("UPDATE wallets SET status = 'ACTIVE', balance = 50.00 WHERE wallet_code = ?", merchWallet.walletCode());
        assertThatThrownBy(() -> refundService.issueRefund(
                merchant.getId(),
                UserRole.MERCHANT,
                new RefundRequest(payment.reference(), new BigDecimal("200.00"), "Remaining")
        ))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);

        // And reconciliation DETECTS that simulated ₹150 corruption WITHOUT silently altering the wallet balance!
        mockMvc.perform(post("/api/v1/admin/reconciliation/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCREPANCY_FOUND"))
                .andExpect(jsonPath("$.discrepanciesFound").value(1))
                .andExpect(jsonPath("$.discrepancies[0].discrepancyType").value("WALLET_LEDGER_MISMATCH"))
                .andExpect(jsonPath("$.discrepancies[0].delta").value("-150.00"));

        // Verify reconciliation did NOT silently edit balance
        Wallet tampered = walletRepository.findByWalletCode(merchWallet.walletCode()).orElseThrow();
        assertThat(tampered.getBalance()).isEqualTo(new BigDecimal("50.00"));

        // Restore test fixture balance and confirm all invariants hold
        jdbcTemplate.update("UPDATE wallets SET balance = 200.00 WHERE wallet_code = ?", merchWallet.walletCode());
        invariantVerifier.assertAllInvariantsHold();
    }
}
