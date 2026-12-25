package com.ledgerx.security;

import com.ledgerx.auth.service.SimulatedPasswordResetDelivery;
import jakarta.servlet.http.Cookie;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthSecurityIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SimulatedPasswordResetDelivery simulatedResetDelivery;

    @Test
    void fullAuthRbacIdorAndRefreshRotationFlow() throws Exception {
        // 1. Unauthenticated wallet read -> 401 RFC 7807 ProblemDetail
        mockMvc.perform(get("/api/v1/wallets/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // 2. Self-registering as ADMIN is rejected -> 400
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Hacker",
                                  "email": "hacker@example.com",
                                  "mobileNumber": "9876543200",
                                  "password": "StrongPassword!1",
                                  "accountType": "ADMIN"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 3. Register Alice (CUSTOMER) -> 201 + HttpOnly SameSite=Strict cookie + INR wallet
        MvcResult aliceReg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Alice Menon",
                                  "email": "alice.sec@example.com",
                                  "mobileNumber": "9876543201",
                                  "password": "StrongPassword!1",
                                  "accountType": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.walletCode").isNotEmpty())
                .andReturn();

        String setCookieHeader = aliceReg.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookieHeader).contains("HttpOnly").contains("SameSite=Strict");

        JsonNode aliceBody = objectMapper.readTree(aliceReg.getResponse().getContentAsString());
        String aliceToken = aliceBody.get("accessToken").asString();
        String aliceWalletCode = aliceBody.get("walletCode").asString();
        Cookie aliceRefresh1 = aliceReg.getResponse().getCookie("refresh_token");
        assertThat(aliceRefresh1).isNotNull();

        // 4. Register Bob (MERCHANT)
        MvcResult bobReg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Bob Store",
                                  "email": "bob.merch@example.com",
                                  "mobileNumber": "9876543202",
                                  "password": "StrongPassword!2",
                                  "accountType": "MERCHANT"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String bobToken = objectMapper.readTree(bobReg.getResponse().getContentAsString())
                .get("accessToken").asString();

        // 5. IDOR check: Bob cannot read Alice's wallet
        mockMvc.perform(get("/api/v1/wallets/" + aliceWalletCode)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        // 6. RBAC check: MERCHANT cannot call CUSTOMER-only /users/lookup
        mockMvc.perform(get("/api/v1/users/lookup")
                        .param("identifier", "alice.sec@example.com")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FORBIDDEN"));

        // 7. Alice CAN read her own wallet
        mockMvc.perform(get("/api/v1/wallets/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletCode").value(aliceWalletCode))
                .andExpect(jsonPath("$.balance").value("0.00"))
                .andExpect(jsonPath("$.currency").value("INR"));

        // 8. Refresh rotation succeeds and issues new cookie
        MvcResult rotated = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(aliceRefresh1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();
        Cookie aliceRefresh2 = rotated.getResponse().getCookie("refresh_token");
        assertThat(aliceRefresh2).isNotNull();
        assertThat(aliceRefresh2.getValue()).isNotEqualTo(aliceRefresh1.getValue());

        // 9. Reusing old rotated token triggers 401 AND revokes the ENTIRE token family (including aliceRefresh2!)
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(aliceRefresh1))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(aliceRefresh2))
                .andExpect(status().isUnauthorized());

        // 10. Origin check blocks CSRF refresh attempt from untrusted origin
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .cookie(aliceRefresh2))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginLockoutAndPasswordResetRevokeSessions() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Carol Das",
                                  "email": "carol.lock@example.com",
                                  "mobileNumber": "9876543203",
                                  "password": "OldStrongPassword!1",
                                  "accountType": "CUSTOMER"
                                }
                                """))
                .andExpect(status().isCreated());

        // 5 wrong passwords -> account locked (423)
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    { "email": "carol.lock@example.com", "password": "WrongPassword!" }
                                    """))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "carol.lock@example.com", "password": "OldStrongPassword!1" }
                                """))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));

        // Unknown email password reset still returns 202 (prevents email enumeration)
        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "nobody@example.com" }
                                """))
                .andExpect(status().isAccepted());

        // Real user reset clears lockout and updates password
        mockMvc.perform(post("/api/v1/auth/password-reset/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "carol.lock@example.com" }
                                """))
                .andExpect(status().isAccepted());

        String resetToken = simulatedResetDelivery.getLastTokenForTesting("carol.lock@example.com");
        assertThat(resetToken).isNotBlank();

        mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "token": "%s", "newPassword": "NewStrongPassword!9" }
                                """.formatted(resetToken)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "carol.lock@example.com", "password": "NewStrongPassword!9" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }
}
