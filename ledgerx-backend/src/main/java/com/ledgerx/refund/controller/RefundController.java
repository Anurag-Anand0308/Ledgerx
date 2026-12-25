package com.ledgerx.refund.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.refund.dto.RefundRequest;
import com.ledgerx.refund.dto.RefundResponseDto;
import com.ledgerx.refund.service.RefundService;
import com.ledgerx.transaction.idempotency.IdempotencyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/refunds")
@Tag(name = "Refunds", description = "Full and partial refunds linked to original transactions")
public class RefundController {

    private final RefundService refundService;
    private final IdempotencyService idempotencyService;

    public RefundController(RefundService refundService, IdempotencyService idempotencyService) {
        this.refundService = refundService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('MERCHANT', 'ADMIN')")
    @Operation(summary = "Issue a full or partial refund linked to the original transaction (idempotent)")
    public ResponseEntity<String> issueRefund(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(name = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @Valid @RequestBody RefundRequest request
    ) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("originalTransactionReference", request.originalTransactionReference().trim().toUpperCase());
        fields.put("amount", MoneyUtils.format(request.amount()));
        fields.put("reason", request.reason().trim());

        return idempotencyService.execute(
                currentUser.userId(),
                "POST:/api/v1/refunds",
                idempotencyKey,
                fields,
                "/api/v1/refunds",
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(refundService.issueRefund(currentUser.userId(), currentUser.role(), request))
        );
    }

    @GetMapping("/{reference}")
    @Operation(summary = "View refund receipt details (participant or ADMIN only)")
    public RefundResponseDto getRefund(
            @PathVariable String reference,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return refundService.getRefundByReference(reference, currentUser.userId(), currentUser.role());
    }
}
