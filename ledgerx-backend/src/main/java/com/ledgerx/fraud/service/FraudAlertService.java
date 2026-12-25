package com.ledgerx.fraud.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.fraud.dto.FraudAlertDto;
import com.ledgerx.fraud.dto.FraudRuleDto;
import com.ledgerx.fraud.dto.UpdateFraudRuleRequest;
import com.ledgerx.fraud.entity.FraudRule;
import com.ledgerx.fraud.repository.FraudRuleRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class FraudAlertService {

    private final JdbcTemplate jdbcTemplate;
    private final FraudRuleRepository fraudRuleRepository;
    private final Clock clock;

    public FraudAlertService(
            JdbcTemplate jdbcTemplate,
            FraudRuleRepository fraudRuleRepository,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.fraudRuleRepository = fraudRuleRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID createAlert(UUID transactionId, UUID fraudRuleId, String severity) {
        UUID alertId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO fraud_alerts (id, transaction_id, fraud_rule_id, severity, review_status, created_at)
                VALUES (?, ?, ?, ?, 'PENDING_REVIEW', ?)
                """,
                alertId, transactionId, fraudRuleId, severity, Timestamp.from(Instant.now(clock))
        );
        return alertId;
    }

    @Transactional(readOnly = true)
    public FraudAlertDto getById(UUID alertId) {
        List<FraudAlertDto> list = jdbcTemplate.query(
                """
                SELECT fa.id, fa.transaction_id, t.reference AS tx_ref, fa.fraud_rule_id, fr.rule_code,
                       fa.severity, fa.review_status, fa.reviewed_by_user_id, fa.review_notes,
                       fa.created_at, fa.reviewed_at
                FROM fraud_alerts fa
                JOIN transactions t ON t.id = fa.transaction_id
                JOIN fraud_rules fr ON fr.id = fa.fraud_rule_id
                WHERE fa.id = ?
                """,
                this::mapAlert,
                alertId
        );
        if (list.isEmpty()) {
            throw new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Fraud alert not found.");
        }
        return list.getFirst();
    }

    @Transactional(readOnly = true)
    public List<FraudAlertDto> listPendingAlerts() {
        return jdbcTemplate.query(
                """
                SELECT fa.id, fa.transaction_id, t.reference AS tx_ref, fa.fraud_rule_id, fr.rule_code,
                       fa.severity, fa.review_status, fa.reviewed_by_user_id, fa.review_notes,
                       fa.created_at, fa.reviewed_at
                FROM fraud_alerts fa
                JOIN transactions t ON t.id = fa.transaction_id
                JOIN fraud_rules fr ON fr.id = fa.fraud_rule_id
                WHERE fa.review_status = 'PENDING_REVIEW'
                ORDER BY fa.created_at ASC
                """,
                this::mapAlert
        );
    }

    @Transactional
    public FraudAlertDto resolveAlert(UUID alertId, String decision, UUID adminUserId, String notes) {
        FraudAlertDto current = getById(alertId);
        if (!"PENDING_REVIEW".equals(current.reviewStatus())) {
            throw new LedgerXException(ErrorCode.INVALID_TRANSACTION_STATE, "Fraud alert has already been reviewed.");
        }
        jdbcTemplate.update(
                """
                UPDATE fraud_alerts
                SET review_status = ?, reviewed_by_user_id = ?, review_notes = ?, reviewed_at = ?
                WHERE id = ?
                """,
                decision, adminUserId, notes, Timestamp.from(Instant.now(clock)), alertId
        );
        return getById(alertId);
    }

    @Transactional(readOnly = true)
    public List<FraudRuleDto> listRules() {
        return fraudRuleRepository.findAll().stream().map(this::toRuleDto).toList();
    }

    @Transactional
    public FraudRuleDto updateRule(String ruleCode, UpdateFraudRuleRequest request) {
        FraudRule rule = fraudRuleRepository.findByRuleCode(ruleCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Fraud rule not found."));
        rule.updateThresholds(
                request.thresholdAmount() == null ? rule.getThresholdAmount() : MoneyUtils.normalize(request.thresholdAmount()),
                request.thresholdCount() == null ? rule.getThresholdCount() : request.thresholdCount(),
                request.windowMinutes() == null ? rule.getWindowMinutes() : request.windowMinutes(),
                request.enabled(),
                Instant.now(clock)
        );
        return toRuleDto(fraudRuleRepository.save(rule));
    }

    @Transactional(readOnly = true)
    public int getVelocityWindowMinutesOrDefault() {
        return fraudRuleRepository.findByRuleCode("VELOCITY_BURST")
                .map(r -> r.getWindowMinutes() == null ? 10 : r.getWindowMinutes())
                .orElse(10);
    }

    private FraudAlertDto mapAlert(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        Timestamp reviewedTs = rs.getTimestamp("reviewed_at");
        return new FraudAlertDto(
                rs.getObject("id", UUID.class),
                rs.getObject("transaction_id", UUID.class),
                rs.getString("tx_ref"),
                rs.getObject("fraud_rule_id", UUID.class),
                rs.getString("rule_code"),
                rs.getString("severity"),
                rs.getString("review_status"),
                rs.getObject("reviewed_by_user_id", UUID.class),
                rs.getString("review_notes"),
                rs.getTimestamp("created_at").toInstant(),
                reviewedTs == null ? null : reviewedTs.toInstant()
        );
    }

    private FraudRuleDto toRuleDto(FraudRule r) {
        return new FraudRuleDto(
                r.getRuleCode(),
                r.getRuleType().name(),
                r.getAppliesToTxType(),
                MoneyUtils.format(r.getThresholdAmount()),
                r.getThresholdCount(),
                r.getWindowMinutes(),
                r.getAction().name(),
                r.isEnabled(),
                r.getUpdatedAt()
        );
    }
}
