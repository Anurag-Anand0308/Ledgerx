package com.ledgerx.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared financial invariant assertions from TESTING.md §2.
 * Call after any integration or concurrency test suite run.
 */
@Component
public class FinancialInvariantVerifier {

    private final JdbcTemplate jdbcTemplate;

    public FinancialInvariantVerifier(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void assertAllInvariantsHold() {
        // 1. Zero negative balances
        Integer negativeWallets = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM wallets WHERE balance < 0",
                Integer.class
        );
        assertThat(negativeWallets).as("negative wallet balances").isZero();

        // 2. Global double-entry balance: SUM(DEBIT) == SUM(CREDIT)
        BigDecimal debits = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0.00) FROM ledger_entries WHERE entry_type = 'DEBIT'",
                BigDecimal.class
        );
        BigDecimal credits = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0.00) FROM ledger_entries WHERE entry_type = 'CREDIT'",
                BigDecimal.class
        );
        assertThat(debits).as("global debits == credits").isEqualByComparingTo(credits);

        // 3. Per-transaction balance check
        List<Map<String, Object>> unbalancedTxs = jdbcTemplate.queryForList(
                """
                SELECT transaction_id,
                       SUM(CASE WHEN entry_type = 'DEBIT' THEN amount ELSE 0 END) AS d,
                       SUM(CASE WHEN entry_type = 'CREDIT' THEN amount ELSE 0 END) AS c
                FROM ledger_entries
                GROUP BY transaction_id
                HAVING SUM(CASE WHEN entry_type = 'DEBIT' THEN amount ELSE 0 END)
                    <> SUM(CASE WHEN entry_type = 'CREDIT' THEN amount ELSE 0 END)
                """
        );
        assertThat(unbalancedTxs).as("unbalanced transactions").isEmpty();

        // 4. Every stored wallet balance matches its ledger-derived liability balance
        List<Map<String, Object>> mismatches = jdbcTemplate.queryForList(
                """
                SELECT w.wallet_code, w.balance,
                       COALESCE(SUM(CASE WHEN le.entry_type = 'CREDIT' THEN le.amount
                                         WHEN le.entry_type = 'DEBIT' THEN -le.amount END), 0.00) AS ledger_balance
                FROM wallets w
                JOIN ledger_accounts la ON la.wallet_id = w.id
                LEFT JOIN ledger_entries le ON le.ledger_account_id = la.id
                GROUP BY w.wallet_code, w.balance
                HAVING w.balance <> COALESCE(SUM(CASE WHEN le.entry_type = 'CREDIT' THEN le.amount
                                                      WHEN le.entry_type = 'DEBIT' THEN -le.amount END), 0.00)
                """
        );
        assertThat(mismatches).as("wallet vs ledger mismatches").isEmpty();

        // 5. Refunded amount range and child REFUND sum consistency
        List<Map<String, Object>> refundMismatches = jdbcTemplate.queryForList(
                """
                SELECT t.id, t.refunded_amount,
                       COALESCE(SUM(r.amount), 0.00) AS child_refund_sum
                FROM transactions t
                LEFT JOIN transactions r ON r.parent_transaction_id = t.id AND r.type = 'REFUND' AND r.status = 'SUCCESS'
                GROUP BY t.id, t.refunded_amount
                HAVING t.refunded_amount <> COALESCE(SUM(r.amount), 0.00)
                """
        );
        assertThat(refundMismatches).as("refund sum mismatches").isEmpty();
    }
}
