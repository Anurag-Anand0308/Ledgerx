package com.ledgerx.integration;

import com.ledgerx.support.FinancialInvariantVerifier;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class IdempotencyIntegrationTest {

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
    private JdbcTemplate jdbcTemplate;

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
    void idempotencyReplayMismatchMissingKeyAndConcurrentDuplicates() throws Exception {
        JsonNode alice = register("Alice Idemp", "alice.idemp@example.com", "9876543701");
        JsonNode bob = register("Bob Idemp", "bob.idemp@example.com", "9876543702");

        String aliceToken = alice.get("accessToken").asString();
        String bobToken = bob.get("accessToken").asString();
        String aliceCode = alice.get("walletCode").asString();
        String bobCode = bob.get("walletCode").asString();

        // Missing Idempotency-Key -> 400
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "500.00" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Seed Alice with ₹1000.00
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "shared-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "1000.00" }
                                """))
                .andExpect(status().isCreated());

        // Same key for a DIFFERENT user (Bob) is allowed independently!
        mockMvc.perform(post("/api/v1/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .header("Idempotency-Key", "shared-key-0001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "amount": "100.00" }
                                """))
                .andExpect(status().isCreated());

        // First transfer with key -> 201
        MvcResult first = mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tx-replay-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "200.00", "description": "Coffee" }
                                """.formatted(bobCode)))
                .andExpect(status().isCreated())
                .andReturn();
        String firstRef = objectMapper.readTree(first.getResponse().getContentAsString()).get("reference").asString();

        // Equivalent replay ("200" normalized to "200.00") -> exact same ref, Idempotent-Replayed: true
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tx-replay-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "200", "description": "Coffee" }
                                """.formatted(bobCode)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.reference").value(firstRef));

        // Payload mismatch with same key -> 422 IDEMPOTENCY_KEY_MISMATCH
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tx-replay-key-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "250.00", "description": "Coffee" }
                                """.formatted(bobCode)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_MISMATCH"));

        // Deterministic 422 rejection replays identically on retry
        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tx-fail-replay-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "9999.00" }
                                """.formatted(bobCode)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        mockMvc.perform(post("/api/v1/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .header("Idempotency-Key", "tx-fail-replay-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "recipientWalletCode": "%s", "amount": "9999.00" }
                                """.formatted(bobCode)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        // 20 CONCURRENT requests with the EXACT same Idempotency-Key -> debited EXACTLY ONCE!
        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger();
        AtomicInteger replayedCount = new AtomicInteger();
        AtomicInteger inProgressCount = new AtomicInteger();

        String concurrentPayload = """
                { "recipientWalletCode": "%s", "amount": "150.00", "description": "Race test" }
                """.formatted(bobCode);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    MvcResult r = mockMvc.perform(post("/api/v1/transfers")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                                    .header("Idempotency-Key", "tx-concurrent-same-key")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(concurrentPayload))
                            .andReturn();
                    int code = r.getResponse().getStatus();
                    if (code == 201 && "true".equals(r.getResponse().getHeader("Idempotent-Replayed"))) {
                        replayedCount.incrementAndGet();
                    } else if (code == 201) {
                        createdCount.incrementAndGet();
                    } else if (code == 409) {
                        inProgressCount.incrementAndGet();
                    } else {
                        throw new AssertionError("Unexpected HTTP status: " + code);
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

        assertThat(createdCount.get()).isEqualTo(1);
        assertThat(createdCount.get() + replayedCount.get() + inProgressCount.get()).isEqualTo(threads);

        // Exactly 1 concurrent transfer row committed; Alice: 1000 - 200 - 150 = 650, Bob: 100 + 200 + 150 = 450
        Integer raceRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE description = 'Race test'",
                Integer.class
        );
        assertThat(raceRows).isEqualTo(1);

        assertThat(walletRepository.findByWalletCode(aliceCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("650.00"));
        assertThat(walletRepository.findByWalletCode(bobCode).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("450.00"));

        invariantVerifier.assertAllInvariantsHold();
    }
}
