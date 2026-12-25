-- =============================================================================
-- V5: Seed configurable velocity fraud rule (disabled by default so baseline
--     throughput/stress tests run unaffected unless enabled by ADMIN)
-- =============================================================================

INSERT INTO fraud_rules (rule_code, rule_type, applies_to_tx_type, threshold_amount, threshold_count, window_minutes, action, enabled)
VALUES ('VELOCITY_BURST', 'VELOCITY_COUNT', 'P2P_TRANSFER', NULL, 5, 10, 'HOLD_REVIEW', false);
