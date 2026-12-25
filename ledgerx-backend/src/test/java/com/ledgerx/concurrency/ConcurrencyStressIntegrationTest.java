package com.ledgerx.concurrency;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.support.FinancialInvariantVerifier;
import com.ledgerx.transaction.dto.DepositRequest;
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
import com.ledgerx.wallet.service.WalletMutationService;
import com.ledgerx.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class ConcurrencyStressIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(ConcurrencyStressIntegrationTest.class);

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
    private WalletMutationService walletMutationService;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private FinancialInvariantVerifier invariantVerifier;

    @Test
    void fiftyConcurrentDebitsPreventDoubleSpending() throws Exception {
        User alice = userService.createUser("Alice Race", "alice.race@example.com", "9876544001", "hash", UserRole.CUSTOMER);
        User bob = userService.createUser("Bob Race", "bob.race@example.com", "9876544002", "hash", UserRole.CUSTOMER);
        WalletDto aliceWallet = walletService.createWalletForUser(alice.getId());
        WalletDto bobWallet = walletService.createWalletForUser(bob.getId());

        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("1000.00"), "Seed"), GatewayOutcomeHint.SUCCESS);

        int threads = 50;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        transferService.transfer(
                                alice.getId(),
                                new TransferRequest(bobWallet.walletCode(), new BigDecimal("100.00"), "Race debit")
                        );
                        succeeded.incrementAndGet();
                    } catch (LedgerXException ex) {
                        if (ex.getErrorCode() == ErrorCode.INSUFFICIENT_FUNDS) {
                            insufficientFunds.incrementAndGet();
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

        assertThat(succeeded.get()).isEqualTo(10);
        assertThat(insufficientFunds.get()).isEqualTo(40);
        assertThat(walletRepository.findByWalletCode(aliceWallet.walletCode()).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("0.00"));
        assertThat(walletRepository.findByWalletCode(bobWallet.walletCode()).orElseThrow().getBalance())
                .isEqualTo(new BigDecimal("1000.00"));
        invariantVerifier.assertAllInvariantsHold();
    }

    @Test
    void oppositeDirectionTransfersNeverDeadlockAndConserveMoney() throws Exception {
        User alice = userService.createUser("Alice DL", "alice.dl@example.com", "9876544003", "hash", UserRole.CUSTOMER);
        User bob = userService.createUser("Bob DL", "bob.dl@example.com", "9876544004", "hash", UserRole.CUSTOMER);
        WalletDto aliceWallet = walletService.createWalletForUser(alice.getId());
        WalletDto bobWallet = walletService.createWalletForUser(bob.getId());

        depositService.deposit(alice.getId(), new DepositRequest(new BigDecimal("5000.00"), "Seed"), GatewayOutcomeHint.SUCCESS);
        depositService.deposit(bob.getId(), new DepositRequest(new BigDecimal("5000.00"), "Seed"), GatewayOutcomeHint.SUCCESS);

        int pairs = 25;
        int totalThreads = pairs * 2;
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger completed = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(totalThreads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < pairs; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    transferService.transfer(
                            alice.getId(),
                            new TransferRequest(bobWallet.walletCode(), new BigDecimal("10.00"), "A->B")
                    );
                    completed.incrementAndGet();
                    return null;
                }));
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    transferService.transfer(
                            bob.getId(),
                            new TransferRequest(aliceWallet.walletCode(), new BigDecimal("10.00"), "B->A")
                    );
                    completed.incrementAndGet();
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(completed.get()).isEqualTo(totalThreads);
        BigDecimal aliceBal = walletRepository.findByWalletCode(aliceWallet.walletCode()).orElseThrow().getBalance();
        BigDecimal bobBal = walletRepository.findByWalletCode(bobWallet.walletCode()).orElseThrow().getBalance();
        assertThat(aliceBal).isEqualTo(new BigDecimal("5000.00"));
        assertThat(bobBal).isEqualTo(new BigDecimal("5000.00"));
        invariantVerifier.assertAllInvariantsHold();
    }

    @Test
    void comparesPessimisticVsOptimisticLockingUnderHotWalletContention() throws Exception {
        User pessUser = userService.createUser("Pess Hot", "pess.hot@example.com", "9876544005", "hash", UserRole.CUSTOMER);
        User optUser = userService.createUser("Opt Hot", "opt.hot@example.com", "9876544006", "hash", UserRole.CUSTOMER);
        UUID pessWalletId = walletRepository.findByWalletCode(walletService.createWalletForUser(pessUser.getId()).walletCode()).orElseThrow().getId();
        UUID optWalletId = walletRepository.findByWalletCode(walletService.createWalletForUser(optUser.getId()).walletCode()).orElseThrow().getId();

        int threads = 30;
        BigDecimal step = new BigDecimal("10.00");

        // 1. Pessimistic locking (SELECT ... FOR UPDATE)
        long pessStart = System.nanoTime();
        AtomicInteger pessSuccess = new AtomicInteger();
        runConcurrentHotUpdates(threads, () -> {
            transactionTemplate.executeWithoutResult(status -> {
                Wallet w = walletMutationService.lockWallet(pessWalletId);
                w.credit(step, Instant.now());
            });
            pessSuccess.incrementAndGet();
        });
        long pessMs = (System.nanoTime() - pessStart) / 1_000_000L;

        // 2. Optimistic locking (@Version + max 5 retries)
        long optStart = System.nanoTime();
        AtomicInteger optSuccess = new AtomicInteger();
        AtomicInteger optRetries = new AtomicInteger();
        AtomicInteger optExhausted = new AtomicInteger();
        runConcurrentHotUpdates(threads, () -> {
            boolean done = false;
            for (int attempt = 1; attempt <= 5; attempt++) {
                try {
                    transactionTemplate.executeWithoutResult(status -> {
                        Wallet w = walletRepository.findById(optWalletId).orElseThrow();
                        w.credit(step, Instant.now());
                        walletRepository.saveAndFlush(w);
                    });
                    optSuccess.incrementAndGet();
                    done = true;
                    break;
                } catch (OptimisticLockingFailureException ex) {
                    optRetries.incrementAndGet();
                }
            }
            if (!done) {
                optExhausted.incrementAndGet();
            }
        });
        long optMs = (System.nanoTime() - optStart) / 1_000_000L;

        log.info("LOCKING_BENCHMARK | threads={} | PESSIMISTIC: ok={}, ms={} | OPTIMISTIC(max 5): ok={}, retries={}, exhausted={}, ms={}",
                threads, pessSuccess.get(), pessMs, optSuccess.get(), optRetries.get(), optExhausted.get(), optMs);

        // Pessimistic guarantees 100% completion without retry storms
        assertThat(pessSuccess.get()).isEqualTo(threads);
        assertThat(walletRepository.findById(pessWalletId).orElseThrow().getBalance())
                .isEqualTo(step.multiply(BigDecimal.valueOf(threads)));
        // Optimistic preserves correctness (no lost updates!) even when some exhaust retries
        assertThat(walletRepository.findById(optWalletId).orElseThrow().getBalance())
                .isEqualTo(step.multiply(BigDecimal.valueOf(optSuccess.get())));
    }

    private void runConcurrentHotUpdates(int threads, Runnable work) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    work.run();
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }
    }
}
