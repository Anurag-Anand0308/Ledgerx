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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class MerchantPaymentIntegrationTest {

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    @Test
    void merchantOnboardingQrPaymentPartialRefundAndImmutableAuditLogs() throws Exception {
        // 1. Register merchant + customer + admin
        MvcResult merchReg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Roast Cafe Owner",
                                  "email": "cafe@example.com",
                                  "mobileNumber": "9876545001",
                                  "password": "StrongPassword!1",
                                  "accountType": "MERCHANT"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode merchJson = objectMapper.readTree(merchReg.getResponse().getContentAsString());
        String merchToken = merchJson.get("accessToken").asString();
        String merchWalletCode = merchJson.get("walletCode").asString();

        MvcResult custReg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Rohan Guest",
                                  "email": "rohan.pay@example.com",
                                  "mobileNumber": "9876545002",
                                  "password": "StrongPassword!2",
                                  "accountType": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode custJson = objectMapper.readTree(custReg.getResponse().getContentAsString());
        String custToken = custJson.get("accessToken").asString();
        String custWalletCode = custJson.get("walletCode").asString();

        User admin = userService.createUser("Admin Pay", "admin.pay@example.com", "9876545003", "hash", UserRole.ADMIN);
        String adminToken = jwtService.issueAccessToken(admin.getId(), admin.getEmail(), UserRole.ADMIN);

        // 2. Merchant creates profile -> PENDING_APPROVAL
        MvcResult profileRes = mockMvc.perform(post("/api/v1/merchants/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + merchToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "businessName": "Roast Cafe", "businessCategory": "FOOD_BEVERAGE" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING_APPROVAL"))
                .andReturn();
        String merchantCode = objectMapper.readTree(profileRes.getResponse().getContentAsString())
                .get("merchantCode").asString();

        // 3. Unapproved merchant BLOCKED from creating QR payment request -> 403
        mockMvc.perform(post("/api/v1/merchants/payment-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + merchToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "450.00", "usageMode": "SINGLE_USE", "description": "Bill #101" }
                                """))
                .andExpect(status().isForbidden());

        // 4. Admin approves merchant -> ACTIVE + emits immutable audit log
        mockMvc.perform(post("/api/v1/admin/merchants/" + merchantCode + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "KYC verified" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("ACTIVE"));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("MERCHANT_APPROVED"));

        // Raw SQL UPDATE/DELETE on audit_logs MUST be rejected by PostgreSQL immutability trigger!
        assertThatThrownBy(() -> jdbcTemplate.update("UPDATE audit_logs SET reason = 'tampered'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM audit_logs"))
                .hasMessageContaining("append-only");

        // 5. Merchant creates SINGLE_USE QR request for ₹450.00
        MvcResult prRes = mockMvc.perform(post("/api/v1/merchants/payment-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + merchToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "450.00", "usageMode": "SINGLE_USE", "description": "Bill #101" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        JsonNode prJson = objectMapper.readTree(prRes.getResponse().getContentAsString());
        String qrToken = prJson.get("qrToken").asString();
        String requestCode = prJson.get("requestCode").asString();

        // 6. Customer funds wallet & resolves opaque QR token
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                        .header("Idempotency-Key", "qr-seed-dep-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "1000.00" }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/payments/requests/" + qrToken)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.merchantBusinessName").value("Roast Cafe"))
                .andExpect(jsonPath("$.amount").value("450.00"));

        // 7. Tampered amount rejected server-side -> 400
        mockMvc.perform(post("/api/v1/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                        .header("Idempotency-Key", "qr-tamper-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "qrToken": "%s", "amount": "10.00" }
                                """.formatted(qrToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 8. Exact amount succeeds -> MERCHANT_PAYMENT, SINGLE_USE marked PAID
        MvcResult payRes = mockMvc.perform(post("/api/v1/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                        .header("Idempotency-Key", "qr-pay-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "qrToken": "%s", "amount": "450.00" }
                                """.formatted(qrToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("MERCHANT_PAYMENT"))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.balanceAfter").value("550.00"))
                .andReturn();
        String payRef = objectMapper.readTree(payRes.getResponse().getContentAsString()).get("reference").asString();

        // 9. Second payment on same SINGLE_USE QR rejected -> 409
        mockMvc.perform(post("/api/v1/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
                        .header("Idempotency-Key", "qr-pay-002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "qrToken": "%s", "amount": "450.00" }
                                """.formatted(qrToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TRANSACTION_STATE"));

        // 10. Expired payment request returns 410 GONE
        jdbcTemplate.update(
                "UPDATE payment_requests SET status = 'PENDING', expires_at = now() - interval '1 minute' WHERE request_code = ?",
                requestCode
        );
        mockMvc.perform(get("/api/v1/payments/requests/" + qrToken)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_REQUEST_EXPIRED"));

        // 11. Merchant issues ₹150.00 partial refund -> customer 700.00, merchant 300.00
        mockMvc.perform(post("/api/v1/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + merchToken)
                        .header("Idempotency-Key", "qr-ref-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "originalTransactionReference": "%s", "amount": "150.00", "reason": "Wrong drink" }
                                """.formatted(payRef)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.remainingRefundableAmount").value("300.00"));

        assertThat(walletRepository.findByWalletCode(custWalletCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("700.00"));
        assertThat(walletRepository.findByWalletCode(merchWalletCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("300.00"));

        invariantVerifier.assertAllInvariantsHold();
    }
}
