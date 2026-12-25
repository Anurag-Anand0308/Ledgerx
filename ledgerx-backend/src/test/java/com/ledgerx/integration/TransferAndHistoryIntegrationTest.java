package com.ledgerx.integration;

import com.ledgerx.common.security.JwtService;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.user.entity.UserRole;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class TransferAndHistoryIntegrationTest {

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
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JsonNode registerCustomer(String name, String email, String mobile) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "email": "%s",
                                  "mobileNumber": "%s",
                                  "password": "StrongPassword!1",
                                  "accountType": "CUSTOMER"
                                }
                                """.formatted(name, email, mobile)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    void p2pTransferAndHistoryFilteringAndSecurityChecks() throws Exception {
        JsonNode alice = registerCustomer("Alice P2P", "alice.p2p@example.com", "9876543601");
        JsonNode bob = registerCustomer("Bob P2P", "bob.p2p@example.com", "9876543602");
        JsonNode carol = registerCustomer("Carol P2P", "carol.p2p@example.com", "9876543603");

        String aliceToken = alice.get("accessToken").asString();
        String bobToken = bob.get("accessToken").asString();
        String carolToken = carol.get("accessToken").asString();
        String aliceCode = alice.get("walletCode").asString();
        String bobCode = bob.get("walletCode").asString();

        // Fund Alice with ₹1000.00
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "p2p-dep-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "1000.00" }
                                """))
                .andExpect(status().isCreated());

        // Self-transfer blocked -> 400
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "p2p-self-002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "10.00" }
                                """.formatted(aliceCode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SELF_TRANSFER_NOT_ALLOWED"));

        // Alice -> Bob ₹350.00
        MvcResult txRes = mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "p2p-transfer-003")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "350.00", "description": "Rent share" }
                                """.formatted(bobCode)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("P2P_TRANSFER"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.sourceWalletCode").value(aliceCode))
                .andExpect(jsonPath("$.targetWalletCode").value(bobCode))
                .andExpect(jsonPath("$.balanceAfter").value("650.00"))
                .andReturn();

        String txRef = objectMapper.readTree(txRes.getResponse().getContentAsString())
                .get("reference").asString();

        // Insufficient funds -> 422
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "p2p-insuff-004")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "999.00" }
                                """.formatted(bobCode)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        // Frozen recipient blocked -> 409
        Wallet bobWallet = walletRepository.findByWalletCode(bobCode).orElseThrow();
        jdbcTemplate.update("UPDATE wallets SET status = 'FROZEN', frozen_reason = 'Check' WHERE id = ?", bobWallet.getId());
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "p2p-frozen-005")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "10.00" }
                                """.formatted(bobCode)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("WALLET_FROZEN"));

        // Verify stored == ledger-derived balances & global debits == credits
        Wallet aliceWallet = walletRepository.findByWalletCode(aliceCode).orElseThrow();
        bobWallet = walletRepository.findByWalletCode(bobCode).orElseThrow();
        assertThat(aliceWallet.getBalance()).isEqualTo(new BigDecimal("650.00"));
        assertThat(bobWallet.getBalance()).isEqualTo(new BigDecimal("350.00"));
        assertThat(ledgerAccountService.deriveWalletBalance(
                ledgerAccountService.getByWalletId(aliceWallet.getId()).getId()
        )).isEqualTo(new BigDecimal("650.00"));
        assertThat(ledgerAccountService.deriveWalletBalance(
                ledgerAccountService.getByWalletId(bobWallet.getId()).getId()
        )).isEqualTo(new BigDecimal("350.00"));
        assertThat(ledgerEntryRepository.sumAllDebits())
                .isEqualByComparingTo(ledgerEntryRepository.sumAllCredits());

        // Bob sees incoming P2P transfer in filtered history
        mockMvc.perform(get("/api/v1/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .param("type", "P2P_TRANSFER")
                        .param("status", "SUCCESS")
                        .param("minAmount", "300.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].reference").value(txRef));

        // IDOR check: Carol cannot read Alice->Bob transaction detail
        mockMvc.perform(get("/api/v1/transactions/" + txRef)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + carolToken))
                .andExpect(status().isForbidden());

        // RBAC check: CUSTOMER cannot read /ledger; ADMIN can!
        mockMvc.perform(get("/api/v1/transactions/" + txRef + "/ledger")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        String adminToken = jwtService.issueAccessToken(UUID.randomUUID(), "admin@ledgerx.local", UserRole.ADMIN);
        mockMvc.perform(get("/api/v1/transactions/" + txRef + "/ledger")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }
}
