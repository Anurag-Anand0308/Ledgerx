package com.ledgerx.transaction.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.transaction.dto.DepositRequest;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.dto.WithdrawalRequest;
import com.ledgerx.transaction.gateway.GatewayOutcomeHint;
import com.ledgerx.transaction.service.DepositService;
import com.ledgerx.transaction.service.WithdrawalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Deposits & Withdrawals", description = "Simulated INR funding and payout operations")
public class DepositWithdrawalController {

    public static final String MOCK_GATEWAY_HEADER = "X-Mock-Gateway-Outcome";

    private final DepositService depositService;
    private final WithdrawalService withdrawalService;
    private final Environment environment;

    public DepositWithdrawalController(
            DepositService depositService,
            WithdrawalService withdrawalService,
            Environment environment
    ) {
        this.depositService = depositService;
        this.withdrawalService = withdrawalService;
        this.environment = environment;
    }

    @PostMapping("/deposits")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Deposit simulated INR into the authenticated customer's wallet")
    public ResponseEntity<TransactionResponseDto> deposit(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody DepositRequest request,
            @RequestHeader(name = MOCK_GATEWAY_HEADER, required = false) String mockOutcomeHeader
    ) {
        GatewayOutcomeHint hint = resolveHint(mockOutcomeHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(depositService.deposit(currentUser.userId(), request, hint));
    }

    @PostMapping("/withdrawals")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT')")
    @Operation(summary = "Withdraw simulated INR from the authenticated user's wallet")
    public ResponseEntity<TransactionResponseDto> withdraw(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody WithdrawalRequest request,
            @RequestHeader(name = MOCK_GATEWAY_HEADER, required = false) String mockOutcomeHeader
    ) {
        GatewayOutcomeHint hint = resolveHint(mockOutcomeHeader);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(withdrawalService.withdraw(currentUser.userId(), request, hint));
    }

    private GatewayOutcomeHint resolveHint(String header) {
        // Strictly ignore simulation headers outside non-production profiles.
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            return GatewayOutcomeHint.SUCCESS;
        }
        return GatewayOutcomeHint.parseOrDefault(header);
    }
}
