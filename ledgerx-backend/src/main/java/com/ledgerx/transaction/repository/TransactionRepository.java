package com.ledgerx.transaction.repository;

import com.ledgerx.transaction.entity.Transaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    Optional<Transaction> findByReference(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transaction t WHERE t.reference = :reference")
    Optional<Transaction> findByReferenceForUpdate(@Param("reference") String reference);

    boolean existsByReference(String reference);

    /**
     * Sums outgoing committed or in-flight transactions inside a rolling window (FR-14).
     * Includes PROCESSING and PENDING_REVIEW so concurrent/held transactions cannot bypass daily caps.
     */
    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM Transaction t
            WHERE t.initiatedByUserId = :userId
              AND t.type IN (
                  com.ledgerx.transaction.entity.TransactionType.P2P_TRANSFER,
                  com.ledgerx.transaction.entity.TransactionType.WITHDRAWAL,
                  com.ledgerx.transaction.entity.TransactionType.MERCHANT_PAYMENT
              )
              AND t.status IN (
                  com.ledgerx.transaction.entity.TransactionStatus.PROCESSING,
                  com.ledgerx.transaction.entity.TransactionStatus.PENDING_REVIEW,
                  com.ledgerx.transaction.entity.TransactionStatus.SUCCESS
              )
              AND t.createdAt >= :since
            """)
    BigDecimal sumOutgoingAmountSince(@Param("userId") UUID userId, @Param("since") Instant since);

    @Query("""
            SELECT COUNT(t)
            FROM Transaction t
            WHERE t.initiatedByUserId = :userId
              AND t.type IN (
                  com.ledgerx.transaction.entity.TransactionType.P2P_TRANSFER,
                  com.ledgerx.transaction.entity.TransactionType.WITHDRAWAL,
                  com.ledgerx.transaction.entity.TransactionType.MERCHANT_PAYMENT
              )
              AND t.status IN (
                  com.ledgerx.transaction.entity.TransactionStatus.PROCESSING,
                  com.ledgerx.transaction.entity.TransactionStatus.PENDING_REVIEW,
                  com.ledgerx.transaction.entity.TransactionStatus.SUCCESS
              )
              AND t.createdAt >= :since
            """)
    long countOutgoingSince(@Param("userId") UUID userId, @Param("since") Instant since);
}
