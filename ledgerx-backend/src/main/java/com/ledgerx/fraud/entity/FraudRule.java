package com.ledgerx.fraud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fraud_rules")
public class FraudRule {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "rule_code", nullable = false, unique = true, length = 64, updatable = false)
    private String ruleCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 32, updatable = false)
    private FraudRuleType ruleType;

    @Column(name = "applies_to_tx_type", length = 32)
    private String appliesToTxType;

    @Column(name = "threshold_amount", precision = 19, scale = 2)
    private BigDecimal thresholdAmount;

    @Column(name = "threshold_count")
    private Integer thresholdCount;

    @Column(name = "window_minutes")
    private Integer windowMinutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20)
    private FraudAction action;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FraudRule() {
        // JPA
    }

    public FraudRule(
            UUID id,
            String ruleCode,
            FraudRuleType ruleType,
            String appliesToTxType,
            BigDecimal thresholdAmount,
            Integer thresholdCount,
            Integer windowMinutes,
            FraudAction action,
            boolean enabled,
            Instant updatedAt
    ) {
        this.id = id;
        this.ruleCode = ruleCode;
        this.ruleType = ruleType;
        this.appliesToTxType = appliesToTxType;
        this.thresholdAmount = thresholdAmount;
        this.thresholdCount = thresholdCount;
        this.windowMinutes = windowMinutes;
        this.action = action;
        this.enabled = enabled;
        this.updatedAt = updatedAt;
    }

    public void updateThresholds(
            BigDecimal thresholdAmount,
            Integer thresholdCount,
            Integer windowMinutes,
            boolean enabled,
            Instant now
    ) {
        this.thresholdAmount = thresholdAmount;
        this.thresholdCount = thresholdCount;
        this.windowMinutes = windowMinutes;
        this.enabled = enabled;
        this.updatedAt = now;
    }

    public boolean appliesTo(String txTypeName) {
        return this.appliesToTxType == null || this.appliesToTxType.equalsIgnoreCase(txTypeName);
    }

    public UUID getId() {
        return id;
    }

    public String getRuleCode() {
        return ruleCode;
    }

    public FraudRuleType getRuleType() {
        return ruleType;
    }

    public String getAppliesToTxType() {
        return appliesToTxType;
    }

    public BigDecimal getThresholdAmount() {
        return thresholdAmount;
    }

    public Integer getThresholdCount() {
        return thresholdCount;
    }

    public Integer getWindowMinutes() {
        return windowMinutes;
    }

    public FraudAction getAction() {
        return action;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
