package com.ledgerx.integration;

import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.transaction.service.TransactionRecordService;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.repository.WalletRepository;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class TransactionRecordIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private UserService userService;

    @Autowired
    private WalletService walletService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private TransactionRecordService transactionRecordService;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void failedTransactionSurvivesRollbackOfFinancialPostingTx() {
        User alice = userService.createUser(
                "Alice Tx", "alice.tx@example.com", "9876543401", "hash", UserRole.CUSTOMER
        );
        WalletDto wallet = walletService.createWalletForUser(alice.getId());
        UUID walletId = walletRepository.findByWalletCode(wallet.walletCode()).orElseThrow().getId();

        // 1. Committed independently via REQUIRES_NEW
        Transaction initiated = transactionRecordService.createInitiated(
                TransactionType.DEPOSIT,
                new BigDecimal("500.00"),
                null,
                walletId,
                null,
                null,
                "Simulated deposit",
                alice.getId()
        );

        // 2. Simulate posting transaction failing and rolling back
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            Transaction inside = transactionRepository.findById(initiated.getId()).orElseThrow();
            inside.markProcessing(java.time.Instant.now());
            inside.markSuccess(java.time.Instant.now());
            transactionRepository.saveAndFlush(inside);
            throw new RuntimeException("Simulated mid-posting failure");
        })).hasMessage("Simulated mid-posting failure");

        // Verify rollback kept status at INITIATED (not SUCCESS!)
        Transaction afterRollback = transactionRepository.findById(initiated.getId()).orElseThrow();
        assertThat(afterRollback.getStatus()).isEqualTo(TransactionStatus.INITIATED);

        // 3. Record failure safely via REQUIRES_NEW
        transactionRecordService.markFailed(initiated.getId(), "GATEWAY_DECLINED", "Mock decline");

        Transaction persistedFailure = transactionRepository.findById(initiated.getId()).orElseThrow();
        assertThat(persistedFailure.getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(persistedFailure.getFailureCode()).isEqualTo("GATEWAY_DECLINED");
        assertThat(persistedFailure.getCompletedAt()).isNotNull();
    }
}
