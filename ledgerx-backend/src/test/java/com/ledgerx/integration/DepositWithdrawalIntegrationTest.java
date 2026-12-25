package com.ledgerx.integration;

import com.ledgerx.ledger.entity.LedgerAccount;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.transaction.controller.DepositWithdrawalController;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DepositWithdrawalIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private LedgerAccountService ledgerAccountService;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void depositAndWithdrawalEndToEndMaintainDoubleEntryInvariants() throws Exception {
        // Register customer
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Neha Kapoor",
                                  "email": "neha.dw@example.com",
                                  "mobileNumber": "9876543501",
                                  "password": "StrongPassword!1",
                                  "accountType": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(reg.getResponse().getContentAsString());
        String token = regJson.get("accessToken").asString();
        String walletCode = regJson.get("walletCode").asString();
        Wallet wallet = walletRepository.findByWalletCode(walletCode).orElseThrow();
        LedgerAccount walletAccount = ledgerAccountService.getByWalletId(wallet.getId());

        // 1. Successful deposit ₹1000.00
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-dep-success-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "1000.00", "description": "Initial top-up" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.balanceAfter").value("1000.00"));

        // 2. Declined deposit -> 422, balance unchanged, FAILED tx retained with 0 ledger entries
        MvcResult declinedDep = mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-dep-decline-002")
                        .header(DepositWithdrawalController.MOCK_GATEWAY_HEADER, "DECLINED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "250.00" }
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("GATEWAY_DECLINED"))
                .andReturn();

        String failedRef = objectMapper.readTree(declinedDep.getResponse().getContentAsString())
                .get("transactionReference").asString();
        Transaction failedTx = transactionRepository.findByReference(failedRef).orElseThrow();
        assertThat(failedTx.getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(ledgerEntryRepository.findByTransactionIdOrderByCreatedAtAsc(failedTx.getId())).isEmpty();

        // 3. Successful withdrawal ₹350.00 -> balance ₹650.00
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-wdr-success-003")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "350.00", "destinationReference": "HDFC000123456789" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("WITHDRAWAL"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.balanceAfter").value("650.00"));

        // 4. Over-withdrawal ₹999.00 -> 422 INSUFFICIENT_FUNDS
        mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-wdr-over-004")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "999.00", "destinationReference": "HDFC000123456789" }
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        // 5. Declined payout withdrawal ₹200.00 -> auto-REVERSED, linked REVERSAL tx created, balance restored to ₹650.00!
        MvcResult declinedWdr = mockMvc.perform(post("/api/v1/withdrawals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-wdr-decline-005")
                        .header(DepositWithdrawalController.MOCK_GATEWAY_HEADER, "DECLINED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "200.00", "destinationReference": "HDFC000123456789" }
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("GATEWAY_DECLINED"))
                .andReturn();

        String reversedRef = objectMapper.readTree(declinedWdr.getResponse().getContentAsString())
                .get("transactionReference").asString();
        Transaction reversedTx = transactionRepository.findByReference(reversedRef).orElseThrow();
        assertThat(reversedTx.getStatus()).isEqualTo(TransactionStatus.REVERSED);
        Integer reversalCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE parent_transaction_id = ? AND type = ?",
                Integer.class, reversedTx.getId(), TransactionType.REVERSAL.name()
        );
        assertThat(reversalCount).isEqualTo(1);

        // 6. Verify financial invariants: stored balance == ledger derived == 650.00 AND global debits == credits
        Wallet finalWallet = walletRepository.findById(wallet.getId()).orElseThrow();
        assertThat(finalWallet.getBalance()).isEqualTo(new BigDecimal("650.00"));
        assertThat(ledgerAccountService.deriveWalletBalance(walletAccount.getId())).isEqualTo(new BigDecimal("650.00"));
        assertThat(ledgerEntryRepository.sumAllDebits()).isEqualByComparingTo(ledgerEntryRepository.sumAllCredits());

        // 7. Frozen wallet blocks deposits -> 409 WALLET_FROZEN
        jdbcTemplate.update("UPDATE wallets SET status = 'FROZEN', frozen_reason = 'Test' WHERE id = ?", wallet.getId());
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("Idempotency-Key", "dw-dep-frozen-006")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "50.00" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("WALLET_FROZEN"));
    }
}
