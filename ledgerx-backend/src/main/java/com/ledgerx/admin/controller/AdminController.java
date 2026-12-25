package com.ledgerx.admin.controller;

import com.ledgerx.admin.dto.AdminReasonRequest;
import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.reconciliation.dto.ReconciliationRunDto;
import com.ledgerx.reconciliation.service.ReconciliationService;
import com.ledgerx.refund.dto.RefundResponseDto;
import com.ledgerx.refund.service.RefundService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletMutationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Orchestration façade only (owns zero repositories/tables per HLD.md).
 * Admins CANNOT arbitrarily mutate balances or delete financial records (FR-16).
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Administration", description = "Wallet freeze/unfreeze, transaction reversal, and reconciliation controls")
public class AdminController {

    private final WalletMutationService walletMutationService;
    private final RefundService refundService;
    private final ReconciliationService reconciliationService;

    public AdminController(
            WalletMutationService walletMutationService,
            RefundService refundService,
            ReconciliationService reconciliationService
    ) {
        this.walletMutationService = walletMutationService;
        this.refundService = refundService;
        this.reconciliationService = reconciliationService;
    }

    @PostMapping("/wallets/{walletCode}/freeze")
    @Operation(summary = "Freeze a wallet with a mandatory reason")
    public WalletDto freezeWallet(
            @PathVariable String walletCode,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        return walletMutationService.freezeWallet(walletCode, request.reason());
    }

    @PostMapping("/wallets/{walletCode}/unfreeze")
    @Operation(summary = "Restore a frozen wallet to ACTIVE")
    public WalletDto unfreezeWallet(@PathVariable String walletCode) {
        return walletMutationService.unfreezeWallet(walletCode);
    }

    @PostMapping("/transactions/{reference}/reverse")
    @Operation(summary = "Execute a full compensating reversal of an unrefunded SUCCESS transfer or payment")
    public RefundResponseDto reverseTransaction(
            @PathVariable String reference,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        return refundService.reverseFullTransaction(admin.userId(), reference, request.reason());
    }

    @PostMapping("/reconciliation/run")
    @Operation(summary = "Trigger an on-demand financial reconciliation run")
    public ReconciliationRunDto triggerReconciliation(@AuthenticationPrincipal AuthenticatedUser admin) {
        return reconciliationService.run("MANUAL", admin.userId());
    }

    @GetMapping("/reconciliation/runs")
    @Operation(summary = "View recent reconciliation runs and discrepancy reports")
    public List<ReconciliationRunDto> listReconciliationRuns(
            @RequestParam(defaultValue = "20") int limit
    ) {
        return reconciliationService.getRecentRuns(limit);
    }
}
