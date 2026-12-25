package com.ledgerx.reconciliation.job;

import com.ledgerx.reconciliation.service.ReconciliationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledgerx.reconciliation.scheduled-enabled", havingValue = "true", matchIfMissing = false)
public class ReconciliationScheduler {

    private final ReconciliationService reconciliationService;

    public ReconciliationScheduler(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @Scheduled(cron = "${ledgerx.reconciliation.cron:0 0 * * * *}")
    public void runScheduledReconciliation() {
        reconciliationService.run("SCHEDULED", null);
    }
}
