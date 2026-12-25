package com.ledgerx.notification.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.notification.dto.NotificationDto;
import com.ledgerx.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "Asynchronous in-app notifications backed by Transactional Outbox + Kafka")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @Operation(summary = "List in-app notifications for the authenticated user")
    public List<NotificationDto> list(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return notificationService.listForUser(currentUser.userId(), unreadOnly, limit);
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Count unread notifications")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return Map.of("unreadCount", notificationService.countUnread(currentUser.userId()));
    }

    @PostMapping("/{id}/read")
    @Operation(summary = "Mark a single notification as read")
    public NotificationDto markRead(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return notificationService.markRead(currentUser.userId(), id);
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark all notifications as read")
    public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        notificationService.markAllRead(currentUser.userId());
        return ResponseEntity.noContent().build();
    }
}
