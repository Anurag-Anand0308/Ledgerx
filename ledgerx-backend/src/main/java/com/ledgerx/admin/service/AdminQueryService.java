package com.ledgerx.admin.service;

import com.ledgerx.admin.dto.AdminSummaryDto;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.user.dto.UserProfileDto;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.entity.UserStatus;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.WalletStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

/**
 * Read-only admin query & reporting façade (zero repositories; never mutates balances or financial history).
 */
@Service
public class AdminQueryService {

    private final JdbcTemplate jdbcTemplate;

    public AdminQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public List<UserProfileDto> listUsers(int limit) {
        int safeLimit = clamp(limit);
        return jdbcTemplate.query(
                """
                SELECT id, full_name, email, mobile_number, role, status, created_at
                FROM users
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new UserProfileDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("email"),
                        rs.getString("mobile_number"),
                        UserRole.valueOf(rs.getString("role")),
                        UserStatus.valueOf(rs.getString("status")),
                        rs.getTimestamp("created_at").toInstant()
                ),
                safeLimit
        );
    }

    @Transactional(readOnly = true)
    public List<WalletDto> listWallets(int limit) {
        int safeLimit = clamp(limit);
        return jdbcTemplate.query(
                """
                SELECT wallet_code, currency, balance, status, frozen_reason, created_at, updated_at
                FROM wallets
                ORDER BY created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new WalletDto(
                        rs.getString("wallet_code"),
                        rs.getString("currency").trim(),
                        MoneyUtils.format(rs.getBigDecimal("balance")),
                        WalletStatus.valueOf(rs.getString("status")),
                        rs.getString("frozen_reason"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()
                ),
                safeLimit
        );
    }

    @Transactional(readOnly = true)
    public List<TransactionResponseDto> listTransactions(int limit) {
        int safeLimit = clamp(limit);
        return jdbcTemplate.query(
                """
                SELECT t.reference, t.type, t.status, t.amount, t.currency,
                       sw.wallet_code AS source_code, tw.wallet_code AS target_code,
                       COALESCE(sm.business_name, su.full_name) AS source_name,
                       COALESCE(tm.business_name, tu.full_name) AS target_name,
                       t.description, t.external_reference, t.failure_code,
                       t.created_at, t.completed_at
                FROM transactions t
                LEFT JOIN wallets sw ON sw.id = t.source_wallet_id
                LEFT JOIN users su ON su.id = sw.user_id
                LEFT JOIN merchants sm ON sm.user_id = sw.user_id
                LEFT JOIN wallets tw ON tw.id = t.target_wallet_id
                LEFT JOIN users tu ON tu.id = tw.user_id
                LEFT JOIN merchants tm ON tm.user_id = tw.user_id
                ORDER BY t.created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> {
                    Timestamp completed = rs.getTimestamp("completed_at");
                    return new TransactionResponseDto(
                            rs.getString("reference"),
                            TransactionType.valueOf(rs.getString("type")),
                            TransactionStatus.valueOf(rs.getString("status")),
                            MoneyUtils.format(rs.getBigDecimal("amount")),
                            rs.getString("currency").trim(),
                            rs.getString("source_code"),
                            rs.getString("target_code"),
                            rs.getString("description"),
                            null,
                            rs.getString("external_reference"),
                            rs.getString("failure_code"),
                            rs.getTimestamp("created_at").toInstant(),
                            completed == null ? null : completed.toInstant(),
                            rs.getString("source_name"),
                            rs.getString("target_name")
                    );
                },
                safeLimit
        );
    }

    @Transactional(readOnly = true)
    public AdminSummaryDto getSummary() {
        long totalUsers = count("SELECT COUNT(*) FROM users");
        long totalWallets = count("SELECT COUNT(*) FROM wallets");
        long activeWallets = count("SELECT COUNT(*) FROM wallets WHERE status = 'ACTIVE'");
        long frozenWallets = count("SELECT COUNT(*) FROM wallets WHERE status = 'FROZEN'");
        long totalTx = count("SELECT COUNT(*) FROM transactions");
        long successTx = count("SELECT COUNT(*) FROM transactions WHERE status = 'SUCCESS'");
        long failedTx = count("SELECT COUNT(*) FROM transactions WHERE status = 'FAILED'");
        long reversedTx = count("SELECT COUNT(*) FROM transactions WHERE status = 'REVERSED'");
        long pendingTx = count("SELECT COUNT(*) FROM transactions WHERE status = 'PENDING_REVIEW'");
        long openAlerts = count("SELECT COUNT(*) FROM fraud_alerts WHERE review_status = 'PENDING_REVIEW'");

        BigDecimal volume = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0.00) FROM transactions WHERE status = 'SUCCESS'",
                BigDecimal.class
        );
        double rate = totalTx == 0 ? 0.0 : Math.round((successTx * 10000.0) / totalTx) / 100.0;

        return new AdminSummaryDto(
                totalUsers, totalWallets, activeWallets, frozenWallets,
                totalTx, successTx, failedTx, reversedTx, pendingTx,
                rate, MoneyUtils.format(volume), openAlerts
        );
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }

    private int clamp(int limit) {
        return Math.min(Math.max(1, limit), 100);
    }
}
