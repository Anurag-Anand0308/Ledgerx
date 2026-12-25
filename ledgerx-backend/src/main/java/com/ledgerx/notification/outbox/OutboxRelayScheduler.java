package com.ledgerx.notification.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledgerx.outbox.relay-enabled", havingValue = "true", matchIfMissing = false)
public class OutboxRelayScheduler {

    private final OutboxRelayService relayService;

    public OutboxRelayScheduler(OutboxRelayService relayService) {
        this.relayService = relayService;
    }

    @Scheduled(fixedDelayString = "${ledgerx.outbox.relay-fixed-delay-ms:2000}")
    public void pollAndPublish() {
        relayService.relayPendingBatch();
    }
}
