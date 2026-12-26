package com.ledgerx.wallet.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.mapper.WalletMapper;
import com.ledgerx.wallet.repository.WalletRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Locked wallet mutation primitives (ADR-005).
 * Propagation.MANDATORY ensures row locks and balance mutations only occur inside an active DB transaction.
 */
@Service
public class WalletMutationService {

    private static final String LOCK_TIMEOUT_SQL = "SET LOCAL lock_timeout = '3s'";

    private final WalletRepository walletRepository;
    private final WalletMapper walletMapper;
    private final EntityManager entityManager;
    private final Clock clock;

    public WalletMutationService(
            WalletRepository walletRepository,
            WalletMapper walletMapper,
            EntityManager entityManager,
            Clock clock
    ) {
        this.walletRepository = walletRepository;
        this.walletMapper = walletMapper;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Transactional
    public WalletDto freezeWallet(String walletCode, String reason) {
        applyLockTimeout();
        Wallet preview = getReadOnlyByCode(walletCode);
        Wallet locked = lockWallet(preview.getId());
        if (locked.getStatus() == com.ledgerx.wallet.entity.WalletStatus.CLOSED) {
            throw new LedgerXException(ErrorCode.WALLET_CLOSED, "Closed wallets cannot be frozen.");
        }
        locked.freeze(reason.trim(), Instant.now(clock));
        return walletMapper.toDto(locked);
    }

    @Transactional
    public WalletDto unfreezeWallet(String walletCode) {
        applyLockTimeout();
        Wallet preview = getReadOnlyByCode(walletCode);
        Wallet locked = lockWallet(preview.getId());
        if (locked.getStatus() == com.ledgerx.wallet.entity.WalletStatus.CLOSED) {
            throw new LedgerXException(ErrorCode.WALLET_CLOSED, "Closed wallets cannot be unfrozen.");
        }
        locked.unfreeze(Instant.now(clock));
        return walletMapper.toDto(locked);
    }

    @Transactional(readOnly = true)
    public Wallet getReadOnlyByUserId(UUID userId) {
        return walletRepository.findByUserId(userId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Wallet not found."));
    }

    @Transactional(readOnly = true)
    public Wallet getReadOnlyByCode(String walletCode) {
        return walletRepository.findByWalletCode(walletCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Wallet not found."));
    }

    @Transactional(readOnly = true)
    public Map<UUID, String> getWalletCodesByIds(java.util.Collection<UUID> walletIds) {
        if (walletIds == null || walletIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> result = new LinkedHashMap<>();
        for (Wallet w : walletRepository.findAllById(walletIds)) {
            result.put(w.getId(), w.getWalletCode());
        }
        return result;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<UUID, String> getWalletDisplayNamesByIds(java.util.Collection<UUID> walletIds) {
        if (walletIds == null || walletIds.isEmpty()) {
            return Map.of();
        }
        List<Object[]> rows = entityManager.createNativeQuery(
                        """
                        SELECT w.id, COALESCE(m.business_name, u.full_name)
                        FROM wallets w
                        JOIN users u ON u.id = w.user_id
                        LEFT JOIN merchants m ON m.user_id = w.user_id
                        WHERE w.id IN (:ids)
                        """
                )
                .setParameter("ids", walletIds)
                .getResultList();
        Map<UUID, String> result = new LinkedHashMap<>();
        for (Object[] row : rows) {
            result.put((UUID) row[0], (String) row[1]);
        }
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Wallet lockWallet(UUID walletId) {
        applyLockTimeout();
        List<Wallet> locked = walletRepository.findAllByIdInOrderByIdAscForUpdate(List.of(walletId));
        if (locked.isEmpty()) {
            throw new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Wallet not found.");
        }
        return locked.getFirst();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, Wallet> lockWalletsInCanonicalOrder(UUID firstWalletId, UUID secondWalletId) {
        applyLockTimeout();
        List<UUID> sortedIds = Stream.of(firstWalletId, secondWalletId)
                .distinct()
                .sorted()
                .toList();
        List<Wallet> locked = walletRepository.findAllByIdInOrderByIdAscForUpdate(sortedIds);
        if (locked.size() != sortedIds.size()) {
            throw new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "One or more wallets not found.");
        }
        Map<UUID, Wallet> map = new LinkedHashMap<>();
        for (Wallet w : locked) {
            map.put(w.getId(), w);
        }
        return map;
    }

    private void applyLockTimeout() {
        entityManager.createNativeQuery(LOCK_TIMEOUT_SQL).executeUpdate();
    }
}
