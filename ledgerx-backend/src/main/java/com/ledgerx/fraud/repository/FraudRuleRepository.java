package com.ledgerx.fraud.repository;

import com.ledgerx.fraud.entity.FraudRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FraudRuleRepository extends JpaRepository<FraudRule, UUID> {

    List<FraudRule> findAllByEnabledTrueOrderByRuleCodeAsc();

    Optional<FraudRule> findByRuleCode(String ruleCode);
}
