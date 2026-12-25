package com.ledgerx.integration;

import com.ledgerx.notification.dto.FinancialEventPayload;
import com.ledgerx.notification.outbox.OutboxEventService;
import com.ledgerx.notification.outbox.OutboxPublisherPort;
import com.ledgerx.notification.outbox.OutboxRelayService;
import com.ledgerx.notification.service.NotificationService;
import com.ledgerx.support.FinancialInvariantVerifier;
import com.ledgerx.transaction.dto.DepositRequest;
import com.ledgerx.transaction.dto.TransferRequest;
import com.ledgerx.transaction.gateway.GatewayOutcomeHint;
import com.ledgerx.transaction.service.DepositService;
import com.ledgerx.transaction.service.TransferService;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.common.security.JwtService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OutboxAndNotificationIntegrationTest {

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
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private OutboxEventService outboxEventService;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    @MockitoBean
    private OutboxPublisherPort outboxPublisher;

    @Test
    void outboxSurvivesKafkaOutageRetriesAndConsumerDeduplicatesRedeliveries() throws Exception {
        // 1. Enqueue outside TX must fail loudly (Propagation.MANDATORY)
        assertThatThrownBy(() -> outboxEventService.enqueueTransactionEvent(
                "TRANSACTION", UUID.randomUUID(), "TEST", "TRANSFER", "LDX-TX-X",
                List.of(new FinancialEventPayload.NotificationTarget(UUID.randomUUID(), "T", "M"))
        )).isInstanceOf(IllegalTransactionStateException.class);

        User alice = userService.createUser("Alice Notif", "alice.notif@example.com", "9876545201", "hash", UserRole.CUSTOMER);
        User bob = userService.createUser("Bob Notif", "bob.notif@example.com", "9876545202", "hash", UserRole.CUSTOMER);
        walletService.createWalletForUser(alice.getId());
        WalletDto bobWallet = walletService.createWalletForUser(bob.getId());

        // 2. Simulate Kafka completely DOWN during deposit & transfer -> financial writes STILL SUCCEED!
        doThrow(new IllegalStateException("Kafka broker unreachable"))
                .when(outboxPublisher).publish(anyString(), anyString(), anyString());

        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("1000.00"), "Seed"), GatewayOutcomeHint.SUCCESS);
        transferService.transfer(alice.getId(), new TransferRequest(bobWallet.walletCode(), new BigDecimal("250.00"), "Lunch"));

        Integer pendingBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE status = 'PENDING'",
                Integer.class
        );
        assertThat(pendingBefore).isEqualTo(2);

        // Relay attempt while Kafka is down -> 0 published, retry_count incremented to 1
        int relayedDuringOutage = outboxRelayService.relayPendingBatch();
        assertThat(relayedDuringOutage).isZero();
        Integer retried = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE status = 'PENDING' AND retry_count = 1",
                Integer.class
        );
        assertThat(retried).isEqualTo(2);

        // 3. Kafka recovers -> force next_attempt_at <= now() and drain outbox
        jdbcTemplate.update("UPDATE outbox_events SET next_attempt_at = now() - interval '1 second'");
        List<String> capturedPayloads = new ArrayList<>();
        doAnswer(inv -> {
            capturedPayloads.add(inv.getArgument(2));
            return null;
        }).when(outboxPublisher).publish(anyString(), anyString(), anyString());

        int relayedAfterRecovery = outboxRelayService.relayPendingBatch();
        assertThat(relayedAfterRecovery).isEqualTo(2);
        assertThat(capturedPayloads).hasSize(2);

        Integer published = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE status = 'PUBLISHED'",
                Integer.class
        );
        assertThat(published).isEqualTo(2);

        // 4. Simulate AT-LEAST-ONCE duplicate delivery -> each event delivered TWICE
        for (String payload : capturedPayloads) {
            assertThat(notificationService.processIncomingEvent(payload)).isTrue();
            assertThat(notificationService.processIncomingEvent(payload)).isFalse(); // duplicate ignored!
        }

        String aliceToken = jwtService.issueAccessToken(alice.getId(), alice.getEmail(), UserRole.CUSTOMER);
        String bobToken = jwtService.issueAccessToken(bob.getId(), bob.getEmail(), UserRole.CUSTOMER);

        // Alice gets EXACTLY 2 notifications (Deposit + Transfer Sent), Bob gets EXACTLY 1 (Transfer Received)
        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(2));

        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1));

        // Ownership check: Bob cannot mark Alice's notification read
        UUID aliceNotifId = notificationService.listForUser(alice.getId(), true, 10).getFirst().id();
        mockMvc.perform(post("/api/v1/notifications/" + aliceNotifId + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isNotFound());

        // Alice marks all read -> unreadCount becomes 0
        mockMvc.perform(post("/api/v1/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));

        invariantVerifier.assertAllInvariantsHold();
    }
}
