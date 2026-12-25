package com.ledgerx.payment.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.payment.dto.PayMerchantRequest;
import com.ledgerx.payment.dto.PaymentRequestViewDto;
import com.ledgerx.payment.service.PaymentService;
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
@RequestMapping("/api/v1/payments")
@Tag(name = "Merchant Payments", description = "Resolve opaque QR tokens and pay approved merchants")
public class PaymentController {

    private final PaymentService paymentService;
    private final IdempotencyService idempotencyService;

    public PaymentController(PaymentService paymentService, IdempotencyService idempotencyService) {
        this.paymentService = paymentService;
        this.idempotencyService = idempotencyService;
    }

    @GetMapping("/requests/{qrToken}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Resolve an opaque QR payment token")
    public PaymentRequestViewDto resolveQr(@PathVariable String qrToken) {
        return paymentService.resolveQrToken(qrToken);
    }

    @PostMapping("/pay")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Pay an approved merchant using an opaque QR token (idempotent)")
    public ResponseEntity<String> pay(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(name = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @Valid @RequestBody PayMerchantRequest request
    ) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("qrToken", request.qrToken().trim());
        fields.put("amount", MoneyUtils.format(request.amount()));
        fields.put("description", request.description() == null ? null : request.description().trim());

        return idempotencyService.execute(
                currentUser.userId(),
                "POST:/api/v1/payments/pay",
                idempotencyKey,
                fields,
                "/api/v1/payments/pay",
                () -> ResponseEntity.status(HttpStatus.CREATED)
                        .body(paymentService.payByQrToken(currentUser.userId(), request))
        );
    }
}
