package com.ledgerx.wallet.entity;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "wallets")
public class Wallet {

    public static final String CURRENCY_INR = "INR";

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "wallet_code", nullable = false, unique = true, length = 32, updatable = false)
    private String walletCode;

    @Column(name = "user_id", nullable = false, unique = true, updatable = false)
    private UUID userId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WalletStatus status;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "frozen_reason", length = 255)
    private String frozenReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Wallet() {
        // JPA
    }

    public Wallet(UUID id, String walletCode, UUID userId, Instant now) {
        this.id = id;
        this.walletCode = walletCode;
        this.userId = userId;
        this.currency = CURRENCY_INR;
        this.balance = MoneyUtils.ZERO;
        this.status = WalletStatus.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void freeze(String reason, Instant now) {
        this.status = WalletStatus.FROZEN;
        this.frozenReason = reason;
        this.updatedAt = now;
    }

    public void unfreeze(Instant now) {
        this.status = WalletStatus.ACTIVE;
        this.frozenReason = null;
        this.updatedAt = now;
    }

    public void requireActive() {
        if (this.status == WalletStatus.FROZEN) {
            throw new LedgerXException(ErrorCode.WALLET_FROZEN, "Wallet is frozen and cannot perform this operation.");
        }
        if (this.status == WalletStatus.CLOSED) {
            throw new LedgerXException(ErrorCode.WALLET_CLOSED, "Wallet is closed.");
        }
    }

    /**
     * Per ADR-008: FROZEN wallets still allow incoming refunds, while CLOSED wallets reject all movements.
     */
    public void requireCanReceiveRefund() {
        if (this.status == WalletStatus.CLOSED) {
            throw new LedgerXException(ErrorCode.WALLET_CLOSED, "Wallet is closed and cannot receive refunds.");
        }
    }

    public void credit(BigDecimal amount, Instant now) {
        BigDecimal normalized = MoneyUtils.requirePositiveInr(amount);
        this.balance = this.balance.add(normalized);
        this.updatedAt = now;
    }

    public void debit(BigDecimal amount, Instant now) {
        BigDecimal normalized = MoneyUtils.requirePositiveInr(amount);
        if (this.balance.compareTo(normalized) < 0) {
            throw new LedgerXException(ErrorCode.INSUFFICIENT_FUNDS, "Available balance is insufficient.");
        }
        this.balance = this.balance.subtract(normalized);
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getWalletCode() {
        return walletCode;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public WalletStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }

    public String getFrozenReason() {
        return frozenReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
