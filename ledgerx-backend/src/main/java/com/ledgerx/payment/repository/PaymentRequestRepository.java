package com.ledgerx.payment.repository;

import com.ledgerx.payment.entity.PaymentRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRequestRepository extends JpaRepository<PaymentRequest, UUID> {

    Optional<PaymentRequest> findByQrToken(String qrToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentRequest p WHERE p.qrToken = :qrToken")
    Optional<PaymentRequest> findByQrTokenForUpdate(@Param("qrToken") String qrToken);

    Optional<PaymentRequest> findByRequestCode(String requestCode);

    List<PaymentRequest> findAllByMerchantIdOrderByCreatedAtDesc(UUID merchantId);
}
