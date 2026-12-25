package com.ledgerx.ledger.repository;

import com.ledgerx.ledger.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByTransactionIdOrderByCreatedAtAsc(UUID transactionId);

    /**
     * Derives wallet liability balance from immutable ledger entries (ADR-003):
     * CREDIT increases balance, DEBIT decreases balance.
     */
    @Query("""
            SELECT COALESCE(SUM(
                CASE WHEN e.entryType = com.ledgerx.ledger.entity.EntryType.CREDIT THEN e.amount
                     ELSE -e.amount
                END
            ), 0)
            FROM LedgerEntry e
            WHERE e.ledgerAccountId = :ledgerAccountId
            """)
    BigDecimal deriveLiabilityBalance(@Param("ledgerAccountId") UUID ledgerAccountId);

    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM LedgerEntry e WHERE e.entryType = com.ledgerx.ledger.entity.EntryType.DEBIT")
    BigDecimal sumAllDebits();

    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM LedgerEntry e WHERE e.entryType = com.ledgerx.ledger.entity.EntryType.CREDIT")
    BigDecimal sumAllCredits();
}
