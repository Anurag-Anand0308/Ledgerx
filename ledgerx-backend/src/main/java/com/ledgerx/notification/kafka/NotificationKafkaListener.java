package com.ledgerx.notification.kafka;

import com.ledgerx.notification.service.NotificationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ledgerx.kafka.enabled", havingValue = "true", matchIfMissing = false)
public class NotificationKafkaListener {

    private final NotificationService notificationService;

    public NotificationKafkaListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = "${ledgerx.outbox.topic:ledgerx.financial-events}")
    public void onFinancialEvent(String payloadJson) {
        notificationService.processIncomingEvent(payloadJson);
    }
}
