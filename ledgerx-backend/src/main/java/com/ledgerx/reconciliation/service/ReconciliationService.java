package com.ledgerx.reconciliation.service;

import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.reconciliation.dto.ReconciliationDiscrepancyDto;
import com.ledgerx.reconciliation.dto.ReconciliationRunDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies financial consistency invariants (FR-15):
 *   1. wallets.balance == SUM(CREDIT) - SUM(DEBIT) per wallet
 *   2. Global SUM(DEBIT) == SUM(CREDIT) across ledger_entries
 *   3. transactions.refunded_amount == SUM(child REFUND amounts)
 *   4. Zero negative wallet balances
 *
 * Strictly READ-ONLY on historical records: never silently modifies wallets or ledger entries.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public ReconciliationService(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationRunDto run(String runType, UUID triggeredByUserId) {
        UUID runId = UUID.randomUUID();
        Instant startedAt = Instant.now(clock);

        jdbcTemplate.update(
                """
                INSERT INTO reconciliation_runs (id, run_type, status, triggered_by_user_id, started_at)
                VALUES (?, ?, 'RUNNING', ?, ?)
                """,
                runId, runType, triggeredByUserId, Timestamp.from(startedAt)
        );

        Integer walletsCheckedObj = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wallets", Integer.class);
        int walletsChecked = walletsCheckedObj == null ? 0 : walletsCheckedObj;

        BigDecimal globalDebits = MoneyUtils.normalize(jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0.00) FROM ledger_entries WHERE entry_type = 'DEBIT'",
                BigDecimal.class
        ));
        BigDecimal globalCredits = MoneyUtils.normalize(jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0.00) FROM ledger_entries WHERE entry_type = 'CREDIT'",
                BigDecimal.class
        ));

        List<ReconciliationDiscrepancyDto> discrepancies = new ArrayList<>();

        // Check 1: Wallet balance vs. ledger-derived liability balance
        List<Map<String, Object>> walletMismatches = jdbcTemplate.queryForList(
                """
                SELECT w.id AS wallet_id, w.balance AS stored_balance,
                       COALESCE(SUM(CASE WHEN le.entry_type = 'CREDIT' THEN le.amount
                                         WHEN le.entry_type = 'DEBIT'  THEN -le.amount END), 0.00) AS ledger_balance
                FROM wallets w
                JOIN ledger_accounts la ON la.wallet_id = w.id
                LEFT JOIN ledger_entries le ON le.ledger_account_id = la.id
                GROUP BY w.id, w.balance
                HAVING w.balance <> COALESCE(SUM(CASE WHEN le.entry_type = 'CREDIT' THEN le.amount
                                                      WHEN le.entry_type = 'DEBIT'  THEN -le.amount END), 0.00)
                """
        );
        for (Map<String, Object> row : walletMismatches) {
            BigDecimal stored = MoneyUtils.normalize((BigDecimal) row.get("stored_balance"));
            BigDecimal derived = MoneyUtils.normalize((BigDecimal) row.get("ledger_balance"));
            discrepancies.add(recordDiscrepancy(
                    runId, "WALLET_LEDGER_MISMATCH", (UUID) row.get("wallet_id"), null, stored, derived, startedAt
            ));
        }

        // Check 2: Global double-entry balance
        if (globalDebits.compareTo(globalCredits) != 0) {
            discrepancies.add(recordDiscrepancy(
                    runId, "GLOBAL_UNBALANCED", null, null, globalDebits, globalCredits, startedAt
            ));
        }

        // Check 3: Refund sum consistency
        List<Map<String, Object>> refundMismatches = jdbcTemplate.queryForList(
                """
                SELECT t.id AS tx_id, t.refunded_amount AS stored_refunded,
                       COALESCE(SUM(r.amount), 0.00) AS child_refund_sum
                FROM transactions t
                LEFT JOIN transactions r ON r.parent_transaction_id = t.id
                     AND r.type = 'REFUND' AND r.status = 'SUCCESS'
                GROUP BY t.id, t.refunded_amount
                HAVING t.refunded_amount <> COALESCE(SUM(r.amount), 0.00)
                """
        );
        for (Map<String, Object> row : refundMismatches) {
            BigDecimal stored = MoneyUtils.normalize((BigDecimal) row.get("stored_refunded"));
            BigDecimal derived = MoneyUtils.normalize((BigDecimal) row.get("child_refund_sum"));
            discrepancies.add(recordDiscrepancy(
                    runId, "REFUND_SUM_MISMATCH", null, (UUID) row.get("tx_id"), stored, derived, startedAt
            ));
        }

        // Check 4: Negative balances
        List<Map<String, Object>> negatives = jdbcTemplate.queryForList(
                "SELECT id, balance FROM wallets WHERE balance < 0"
        );
        for (Map<String, Object> row : negatives) {
            BigDecimal stored = MoneyUtils.normalize((BigDecimal) row.get("balance"));
            discrepancies.add(recordDiscrepancy(
                    runId, "NEGATIVE_BALANCE", (UUID) row.get("id"), null, stored, MoneyUtils.ZERO, startedAt
            ));
        }

        String finalStatus = discrepancies.isEmpty() ? "MATCHED" : "DISCREPANCY_FOUND";
        Instant completedAt = Instant.now(clock);
        jdbcTemplate.update(
                """
                UPDATE reconciliation_runs
                SET status = ?,
                    wallets_checked = ?,
                    discrepancies_found = ?,
                    global_debit_total = ?,
                    global_credit_total = ?,
                    completed_at = ?
                WHERE id = ?
                """,
                finalStatus,
                walletsChecked,
                discrepancies.size(),
                globalDebits,
                globalCredits,
                Timestamp.from(completedAt),
                runId
        );

        if (!discrepancies.isEmpty()) {
            log.error("Reconciliation run {} found {} discrepancy(ies)!", runId, discrepancies.size());
        } else {
            log.info("Reconciliation run {} MATCHED ({} wallets checked, global debits=credits={})",
                    runId, walletsChecked, MoneyUtils.format(globalDebits));
        }

        return new ReconciliationRunDto(
                runId,
                runType,
                finalStatus,
                walletsChecked,
                discrepancies.size(),
                MoneyUtils.format(globalDebits),
                MoneyUtils.format(globalCredits),
                triggeredByUserId,
                startedAt,
                completedAt,
                discrepancies
        );
    }

    @Transactional(readOnly = true)
    public List<ReconciliationRunDto> getRecentRuns(int limit) {
        int safeLimit = Math.min(Math.max(1, limit), 100);
        List<Map<String, Object>> runs = jdbcTemplate.queryForList(
                """
                SELECT id, run_type, status, wallets_checked, discrepancies_found,
                       global_debit_total, global_credit_total, triggered_by_user_id,
                       started_at, completed_at
                FROM reconciliation_runs
                ORDER BY started_at DESC
                LIMIT ?
                """,
                safeLimit
        );

        List<ReconciliationRunDto> result = new ArrayList<>(runs.size());
        for (Map<String, Object> r : runs) {
            UUID runId = (UUID) r.get("id");
            List<ReconciliationDiscrepancyDto> discs = jdbcTemplate.query(
                    """
                    SELECT id, discrepancy_type, wallet_id, transaction_id,
                           stored_value, ledger_derived_value, delta, resolution_status, created_at
                    FROM reconciliation_discrepancies
                    WHERE run_id = ?
                    ORDER BY created_at ASC
                    """,
                    (rs, rowNum) -> new ReconciliationDiscrepancyDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("discrepancy_type"),
                            rs.getObject("wallet_id", UUID.class),
                            rs.getObject("transaction_id", UUID.class),
                            MoneyUtils.format(rs.getBigDecimal("stored_value")),
                            MoneyUtils.format(rs.getBigDecimal("ledger_derived_value")),
                            MoneyUtils.format(rs.getBigDecimal("delta")),
                            rs.getString("resolution_status"),
                            rs.getTimestamp("created_at").toInstant()
                    ),
                    runId
            );
            Timestamp completedTs = (Timestamp) r.get("completed_at");
            result.add(new ReconciliationRunDto(
                    runId,
                    (String) r.get("run_type"),
                    (String) r.get("status"),
                    ((Number) r.get("wallets_checked")).intValue(),
                    ((Number) r.get("discrepancies_found")).intValue(),
                    MoneyUtils.format((BigDecimal) r.get("global_debit_total")),
                    MoneyUtils.format((BigDecimal) r.get("global_credit_total")),
                    (UUID) r.get("triggered_by_user_id"),
                    ((Timestamp) r.get("started_at")).toInstant(),
                    completedTs == null ? null : completedTs.toInstant(),
                    discs
            ));
        }
        return result;
    }

    private ReconciliationDiscrepancyDto recordDiscrepancy(
            UUID runId,
            String type,
            UUID walletId,
            UUID txId,
            BigDecimal stored,
            BigDecimal derived,
            Instant now
    ) {
        UUID id = UUID.randomUUID();
        BigDecimal delta = stored.subtract(derived);
        jdbcTemplate.update(
                """
                INSERT INTO reconciliation_discrepancies
                    (id, run_id, discrepancy_type, wallet_id, transaction_id,
                     stored_value, ledger_derived_value, delta, resolution_status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?)
                """,
                id, runId, type, walletId, txId, stored, derived, delta, Timestamp.from(now)
        );
        return new ReconciliationDiscrepancyDto(
                id, type, walletId, txId,
                MoneyUtils.format(stored),
                MoneyUtils.format(derived),
                MoneyUtils.format(delta),
                "OPEN",
                now
        );
    }
}
