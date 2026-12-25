package com.ledgerx.admin.controller;

import com.ledgerx.admin.dto.AdminReasonRequest;
import com.ledgerx.audit.dto.AuditLogDto;
import com.ledgerx.audit.service.AuditLogService;
import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.payment.dto.MerchantDto;
import com.ledgerx.payment.service.MerchantService;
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
import java.util.Map;

/**
 * Orchestration façade only (owns zero repositories/tables per HLD.md).
 * Admins CANNOT arbitrarily mutate balances or delete financial records (FR-16).
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Administration", description = "Merchant approval, wallet freeze/unfreeze, reversal, reconciliation, and audit logs")
public class AdminController {

    private final WalletMutationService walletMutationService;
    private final RefundService refundService;
    private final ReconciliationService reconciliationService;
    private final MerchantService merchantService;
    private final AuditLogService auditLogService;

    public AdminController(
            WalletMutationService walletMutationService,
            RefundService refundService,
            ReconciliationService reconciliationService,
            MerchantService merchantService,
            AuditLogService auditLogService
    ) {
        this.walletMutationService = walletMutationService;
        this.refundService = refundService;
        this.reconciliationService = reconciliationService;
        this.merchantService = merchantService;
        this.auditLogService = auditLogService;
    }

    @PostMapping("/merchants/{merchantCode}/approve")
    @Operation(summary = "Approve a PENDING_APPROVAL merchant so they can accept payments")
    public MerchantDto approveMerchant(
            @PathVariable String merchantCode,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        return merchantService.approveMerchant(admin.userId(), merchantCode, request.reason());
    }

    @PostMapping("/merchants/{merchantCode}/suspend")
    @Operation(summary = "Suspend a merchant account")
    public MerchantDto suspendMerchant(
            @PathVariable String merchantCode,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        return merchantService.suspendMerchant(admin.userId(), merchantCode, request.reason());
    }

    @PostMapping("/wallets/{walletCode}/freeze")
    @Operation(summary = "Freeze a wallet with a mandatory reason")
    public WalletDto freezeWallet(
            @PathVariable String walletCode,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        WalletDto updated = walletMutationService.freezeWallet(walletCode, request.reason());
        auditLogService.record(
                admin.userId(), "ADMIN", "WALLET_FROZEN", "WALLET", null,
                null, Map.of("walletCode", updated.walletCode(), "status", updated.status().name()),
                request.reason()
        );
        return updated;
    }

    @PostMapping("/wallets/{walletCode}/unfreeze")
    @Operation(summary = "Restore a frozen wallet to ACTIVE")
    public WalletDto unfreezeWallet(
            @PathVariable String walletCode,
            @AuthenticationPrincipal AuthenticatedUser admin
    ) {
        WalletDto updated = walletMutationService.unfreezeWallet(walletCode);
        auditLogService.record(
                admin.userId(), "ADMIN", "WALLET_UNFROZEN", "WALLET", null,
                Map.of("status", "FROZEN"),
                Map.of("walletCode", updated.walletCode(), "status", updated.status().name()),
                "Admin unfreeze"
        );
        return updated;
    }

    @PostMapping("/transactions/{reference}/reverse")
    @Operation(summary = "Execute a full compensating reversal of an unrefunded SUCCESS transfer or payment")
    public RefundResponseDto reverseTransaction(
            @PathVariable String reference,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        RefundResponseDto result = refundService.reverseFullTransaction(admin.userId(), reference, request.reason());
        auditLogService.record(
                admin.userId(), "ADMIN", "TRANSACTION_REVERSED", "TRANSACTION", null,
                Map.of("reference", reference, "status", "SUCCESS"),
                Map.of("reversalReference", result.reference(), "status", "REVERSED"),
                request.reason()
        );
        return result;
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

    @GetMapping("/audit-logs")
    @Operation(summary = "View recent immutable audit log records")
    public List<AuditLogDto> listAuditLogs(@RequestParam(defaultValue = "50") int limit) {
        return auditLogService.getRecent(limit);
    }
}
