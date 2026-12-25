package com.ledgerx.integration;

import com.ledgerx.common.security.JwtService;
import com.ledgerx.support.FinancialInvariantVerifier;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CsvAndFraudQueueIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    private JsonNode register(String name, String email, String mobile) throws Exception {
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
    void velocityRuleHoldsSuspiciousTransferUntilAdminApprovesAndCsvExportsSafely() throws Exception {
        JsonNode alice = register("Alice Vel", "alice.vel@example.com", "9876545101");
        JsonNode bob = register("Bob Vel", "bob.vel@example.com", "9876545102");
        User admin = userService.createUser("Admin Vel", "admin.vel@example.com", "9876545103", "hash", UserRole.ADMIN);

        String aliceToken = alice.get("accessToken").asString();
        String bobCode = bob.get("walletCode").asString();
        String aliceCode = alice.get("walletCode").asString();
        String adminToken = jwtService.issueAccessToken(admin.getId(), admin.getEmail(), UserRole.ADMIN);

        // Enable VELOCITY_BURST rule with threshold = 2 transfers in 10 minutes
        mockMvc.perform(patch("/api/v1/admin/fraud/rules/VELOCITY_BURST")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "thresholdCount": 2, "windowMinutes": 10, "enabled": true }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        // Fund Alice with ₹1,000
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "vel-dep-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "1000.00", "description": "=cmd_injection_test" }
                                """))
                .andExpect(status().isCreated());

        // Transfers 1 & 2 succeed (201)
        for (int i = 1; i <= 2; i++) {
            mockMvc.perform(post("/api/v1/transfers")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                            .header("Idempotency-Key", "vel-tx-00" + i)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    { "recipientWalletCode": "%s", "amount": "100.00" }
                                    """.formatted(bobCode)))
                    .andExpect(status().isCreated());
        }

        // Transfer 3 triggers VELOCITY_BURST -> 202 Accepted (PENDING_REVIEW) & creates fraud alert!
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "vel-tx-003")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "150.00" }
                                """.formatted(bobCode)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));

        // Alice still has 800.00 (held tx not debited yet!)
        assertThat(walletRepository.findByWalletCode(aliceCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("800.00"));

        // Admin inspects alert queue & approves it
        MvcResult alertsRes = mockMvc.perform(get("/api/v1/admin/fraud/alerts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andReturn();
        String alertId = objectMapper.readTree(alertsRes.getResponse().getContentAsString())
                .get(0).get("id").asString();

        mockMvc.perform(post("/api/v1/admin/fraud/alerts/" + alertId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Verified with customer" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        assertThat(walletRepository.findByWalletCode(aliceCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("650.00"));

        // Export CSV -> sanitized formula injection + IST timestamp
        MvcResult csvRes = mockMvc.perform(get("/api/v1/transactions/export")
                        .param("format", "csv")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ledgerx-statement.csv\""))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andReturn();
        String csv = csvRes.getResponse().getContentAsString();
        assertThat(csv).contains("'=cmd_injection_test");
        assertThat(csv).contains("IST");

        // Admin summary endpoint reports exact totals
        mockMvc.perform(get("/api/v1/admin/reports/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransactions").value(4))
                .andExpect(jsonPath("$.succeededTransactions").value(4))
                .andExpect(jsonPath("$.openFraudAlerts").value(0));

        // Disable rule again cleanly so nothing leaks
        mockMvc.perform(patch("/api/v1/admin/fraud/rules/VELOCITY_BURST")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "thresholdCount": 5, "windowMinutes": 10, "enabled": false }
                                """))
                .andExpect(status().isOk());

        invariantVerifier.assertAllInvariantsHold();
    }
}
