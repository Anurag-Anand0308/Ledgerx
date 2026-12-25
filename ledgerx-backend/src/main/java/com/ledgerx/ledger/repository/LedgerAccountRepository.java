package com.ledgerx.ledger.repository;

import com.ledgerx.ledger.entity.LedgerAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    Optional<LedgerAccount> findByAccountCode(String accountCode);

    Optional<LedgerAccount> findByWalletId(UUID walletId);

    boolean existsByWalletId(UUID walletId);
}
