package com.ledgerx.integration;

import com.ledgerx.ledger.dto.LedgerLine;
import com.ledgerx.ledger.dto.LedgerPostingCommand;
import com.ledgerx.ledger.entity.EntryType;
import com.ledgerx.ledger.entity.LedgerAccount;
import com.ledgerx.ledger.entity.LedgerAccountType;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.ledger.service.LedgerPostingService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
class LedgerIntegrationTest {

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
    private LedgerAccountService ledgerAccountService;

    @Autowired
    private LedgerPostingService ledgerPostingService;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void clearingAccountsExistAndLedgerImmutabilityTriggerBlocksMutations() {
        LedgerAccount depositClearing = ledgerAccountService.getClearingAccount(LedgerAccountService.SYS_DEPOSIT_CLEARING);
        LedgerAccount withdrawalClearing = ledgerAccountService.getClearingAccount(LedgerAccountService.SYS_WITHDRAWAL_CLEARING);
        assertThat(depositClearing.getAccountType()).isEqualTo(LedgerAccountType.SYSTEM_CLEARING);
        assertThat(withdrawalClearing.getAccountType()).isEqualTo(LedgerAccountType.SYSTEM_CLEARING);

        User alice = userService.createUser(
                "Alice Ledger", "alice.led@example.com", "9876543301", "hash", UserRole.CUSTOMER
        );
        WalletDto walletDto = walletService.createWalletForUser(alice.getId());
        UUID walletId = walletRepository.findByWalletCode(walletDto.walletCode()).orElseThrow().getId();
        LedgerAccount aliceAccount = ledgerAccountService.getByWalletId(walletId);
        assertThat(aliceAccount.getAccountType()).isEqualTo(LedgerAccountType.USER_WALLET);

        // Posting OUTSIDE a DB transaction must fail loudly (Propagation.MANDATORY)
        LedgerPostingCommand outsideTxCmd = new LedgerPostingCommand(UUID.randomUUID(), List.of(
                new LedgerLine(depositClearing.getId(), EntryType.DEBIT, new BigDecimal("500.00"), "INR", null, "in"),
                new LedgerLine(aliceAccount.getId(), EntryType.CREDIT, new BigDecimal("500.00"), "INR", new BigDecimal("500.00"), "in")
        ));
        assertThatThrownBy(() -> ledgerPostingService.postDoubleEntry(outsideTxCmd))
                .isInstanceOf(IllegalTransactionStateException.class);

        // Insert valid transaction row and post balanced deposit entries inside TX
        UUID txId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO transactions (id, reference, type, status, amount, currency, target_wallet_id, initiated_by_user_id)
                VALUES (?, 'LDX-TX-TEST-DEP1', 'DEPOSIT', 'SUCCESS', 500.00, 'INR', ?, ?)
                """,
                txId, walletId, alice.getId()
        );

        transactionTemplate.executeWithoutResult(status -> ledgerPostingService.postDoubleEntry(
                new LedgerPostingCommand(txId, List.of(
                        new LedgerLine(depositClearing.getId(), EntryType.DEBIT, new BigDecimal("500.00"), "INR", null, "Deposit clearing"),
                        new LedgerLine(aliceAccount.getId(), EntryType.CREDIT, new BigDecimal("500.00"), "INR", new BigDecimal("500.00"), "Deposit credit")
                ))
        ));

        assertThat(ledgerAccountService.deriveWalletBalance(aliceAccount.getId()))
                .isEqualTo(new BigDecimal("500.00"));
        assertThat(ledgerEntryRepository.sumAllDebits())
                .isEqualByComparingTo(ledgerEntryRepository.sumAllCredits());

        // Immutability trigger blocks UPDATE and DELETE
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_entries SET amount = 9999.00 WHERE transaction_id = ?", txId
        )).hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM ledger_entries WHERE transaction_id = ?", txId
        )).hasMessageContaining("append-only");
    }

    @Test
    void databaseRejectsSelfTransferAndNonPositiveTransactionAmount() {
        User bob = userService.createUser(
                "Bob Self", "bob.self@example.com", "9876543302", "hash", UserRole.CUSTOMER
        );
        WalletDto walletDto = walletService.createWalletForUser(bob.getId());
        UUID walletId = walletRepository.findByWalletCode(walletDto.walletCode()).orElseThrow().getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO transactions (id, reference, type, status, amount, currency, source_wallet_id, target_wallet_id, initiated_by_user_id)
                VALUES (?, 'LDX-TX-SELF-1', 'P2P_TRANSFER', 'INITIATED', 10.00, 'INR', ?, ?, ?)
                """,
                UUID.randomUUID(), walletId, walletId, bob.getId()
        )).hasMessageContaining("ck_transactions_no_self_transfer");

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO transactions (id, reference, type, status, amount, currency, target_wallet_id, initiated_by_user_id)
                VALUES (?, 'LDX-TX-ZERO-1', 'DEPOSIT', 'INITIATED', 0.00, 'INR', ?, ?)
                """,
                UUID.randomUUID(), walletId, bob.getId()
        )).hasMessageContaining("ck_transactions_amount_positive");
    }
}
