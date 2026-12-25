package com.ledgerx.wallet.repository;

import com.ledgerx.wallet.entity.Wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    Optional<Wallet> findByUserId(UUID userId);

    Optional<Wallet> findByWalletCode(String walletCode);

    boolean existsByUserId(UUID userId);

    boolean existsByWalletCode(String walletCode);

    /**
     * Acquires pessimistic row locks (SELECT ... FOR UPDATE) in ascending UUID order
     * to prevent opposite-direction deadlocks (ADR-005).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.id IN :ids ORDER BY w.id ASC")
    List<Wallet> findAllByIdInOrderByIdAscForUpdate(@Param("ids") Collection<UUID> ids);
}
