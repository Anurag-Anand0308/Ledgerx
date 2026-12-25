package com.ledgerx.payment.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.payment.dto.CreateMerchantProfileRequest;
import com.ledgerx.payment.dto.CreatePaymentRequestDto;
import com.ledgerx.payment.dto.MerchantDto;
import com.ledgerx.payment.dto.PaymentRequestViewDto;
import com.ledgerx.payment.service.MerchantService;
import com.ledgerx.payment.service.PaymentService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/merchants")
@PreAuthorize("hasRole('MERCHANT')")
@Tag(name = "Merchants", description = "Merchant onboarding profile and QR payment request management")
public class MerchantController {

    private final MerchantService merchantService;
    private final PaymentService paymentService;

    public MerchantController(MerchantService merchantService, PaymentService paymentService) {
        this.merchantService = merchantService;
        this.paymentService = paymentService;
    }

    @PostMapping("/profile")
    @Operation(summary = "Submit merchant business profile (starts in PENDING_APPROVAL)")
    public ResponseEntity<MerchantDto> createProfile(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody CreateMerchantProfileRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(merchantService.createProfile(currentUser.userId(), request));
    }

    @GetMapping("/me")
    @Operation(summary = "View merchant profile and approval status")
    public MerchantDto getMe(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return merchantService.getMyProfile(currentUser.userId());
    }

    @PostMapping("/payment-requests")
    @Operation(summary = "Create a SINGLE_USE or MULTI_USE opaque QR payment request")
    public ResponseEntity<PaymentRequestViewDto> createPaymentRequest(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody CreatePaymentRequestDto request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(paymentService.createPaymentRequest(currentUser.userId(), request));
    }

    @GetMapping("/payment-requests")
    @Operation(summary = "List merchant's payment requests")
    public List<PaymentRequestViewDto> listPaymentRequests(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return paymentService.listMyPaymentRequests(currentUser.userId());
    }

    @PostMapping("/payment-requests/{requestCode}/cancel")
    @Operation(summary = "Cancel an unpaid PENDING payment request")
    public PaymentRequestViewDto cancelPaymentRequest(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable String requestCode
    ) {
        return paymentService.cancelPaymentRequest(currentUser.userId(), requestCode);
    }
}
