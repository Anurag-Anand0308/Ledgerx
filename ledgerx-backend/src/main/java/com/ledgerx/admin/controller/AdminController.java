package com.ledgerx.admin.controller;

import com.ledgerx.admin.dto.AdminReasonRequest;
import com.ledgerx.admin.dto.AdminSummaryDto;
import com.ledgerx.admin.service.AdminQueryService;
import com.ledgerx.audit.dto.AuditLogDto;
import com.ledgerx.audit.service.AuditLogService;
import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.fraud.dto.FraudAlertDto;
import com.ledgerx.fraud.dto.FraudRuleDto;
import com.ledgerx.fraud.dto.UpdateFraudRuleRequest;
import com.ledgerx.fraud.service.FraudAlertService;
import com.ledgerx.payment.dto.MerchantDto;
import com.ledgerx.payment.service.MerchantService;
import com.ledgerx.reconciliation.dto.ReconciliationRunDto;
import com.ledgerx.reconciliation.service.ReconciliationService;
import com.ledgerx.refund.dto.RefundResponseDto;
import com.ledgerx.refund.service.RefundService;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.service.TransferService;
import com.ledgerx.user.dto.UserProfileDto;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletMutationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestration façade only (owns zero repositories/tables per HLD.md).
 * Admins CANNOT arbitrarily mutate balances or delete financial records (FR-16).
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Administration", description = "Users, wallets, merchants, fraud queue, reconciliation, audit logs, and reports")
public class AdminController {

    private final WalletMutationService walletMutationService;
    private final RefundService refundService;
    private final ReconciliationService reconciliationService;
    private final MerchantService merchantService;
    private final AuditLogService auditLogService;
    private final FraudAlertService fraudAlertService;
    private final TransferService transferService;
    private final AdminQueryService adminQueryService;

    public AdminController(
            WalletMutationService walletMutationService,
            RefundService refundService,
            ReconciliationService reconciliationService,
            MerchantService merchantService,
            AuditLogService auditLogService,
            FraudAlertService fraudAlertService,
            TransferService transferService,
            AdminQueryService adminQueryService
    ) {
        this.walletMutationService = walletMutationService;
        this.refundService = refundService;
        this.reconciliationService = reconciliationService;
        this.merchantService = merchantService;
        this.auditLogService = auditLogService;
        this.fraudAlertService = fraudAlertService;
        this.transferService = transferService;
        this.adminQueryService = adminQueryService;
    }

    @GetMapping("/users")
    @Operation(summary = "List registered users (never exposes password hashes)")
    public List<UserProfileDto> listUsers(@RequestParam(defaultValue = "50") int limit) {
        return adminQueryService.listUsers(limit);
    }

    @GetMapping("/wallets")
    @Operation(summary = "List wallets and statuses")
    public List<WalletDto> listWallets(@RequestParam(defaultValue = "50") int limit) {
        return adminQueryService.listWallets(limit);
    }

    @GetMapping("/transactions")
    @Operation(summary = "Monitor recent transactions across all wallets")
    public List<TransactionResponseDto> listTransactions(@RequestParam(defaultValue = "50") int limit) {
        return adminQueryService.listTransactions(limit);
    }

    @GetMapping("/reports/summary")
    @Operation(summary = "System summary metrics (counts, success rate, total volume)")
    public AdminSummaryDto getSummary() {
        return adminQueryService.getSummary();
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

    @GetMapping("/fraud/alerts")
    @Operation(summary = "List PENDING_REVIEW flagged transactions")
    public List<FraudAlertDto> listPendingFraudAlerts() {
        return fraudAlertService.listPendingAlerts();
    }

    @PostMapping("/fraud/alerts/{alertId}/approve")
    @Operation(summary = "Approve a held PENDING_REVIEW transfer and execute it atomically")
    public TransactionResponseDto approveFraudAlert(
            @PathVariable UUID alertId,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        FraudAlertDto alert = fraudAlertService.getById(alertId);
        TransactionResponseDto tx = transferService.executeApprovedHeldTransfer(alert.transactionId());
        fraudAlertService.resolveAlert(alertId, "APPROVED", admin.userId(), request.reason());
        auditLogService.record(
                admin.userId(), "ADMIN", "FRAUD_ALERT_APPROVED", "TRANSACTION", alert.transactionId(),
                Map.of("status", "PENDING_REVIEW"),
                Map.of("status", tx.status().name(), "reference", tx.reference()),
                request.reason()
        );
        return tx;
    }

    @PostMapping("/fraud/alerts/{alertId}/reject")
    @Operation(summary = "Reject a held PENDING_REVIEW transfer and mark it FAILED")
    public FraudAlertDto rejectFraudAlert(
            @PathVariable UUID alertId,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody AdminReasonRequest request
    ) {
        FraudAlertDto alert = fraudAlertService.getById(alertId);
        transferService.rejectHeldTransfer(alert.transactionId(), request.reason());
        FraudAlertDto resolved = fraudAlertService.resolveAlert(alertId, "REJECTED", admin.userId(), request.reason());
        auditLogService.record(
                admin.userId(), "ADMIN", "FRAUD_ALERT_REJECTED", "TRANSACTION", alert.transactionId(),
                Map.of("status", "PENDING_REVIEW"),
                Map.of("status", "FAILED"),
                request.reason()
        );
        return resolved;
    }

    @GetMapping("/fraud/rules")
    @Operation(summary = "List configurable fraud detection rules")
    public List<FraudRuleDto> listFraudRules() {
        return fraudAlertService.listRules();
    }

    @PatchMapping("/fraud/rules/{ruleCode}")
    @Operation(summary = "Update a fraud rule threshold or enabled flag")
    public FraudRuleDto updateFraudRule(
            @PathVariable String ruleCode,
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody UpdateFraudRuleRequest request
    ) {
        FraudRuleDto updated = fraudAlertService.updateRule(ruleCode, request);
        auditLogService.record(
                admin.userId(), "ADMIN", "FRAUD_RULE_UPDATED", "FRAUD_RULE", null,
                null, Map.of("ruleCode", updated.ruleCode(), "enabled", updated.enabled()),
                "Updated via admin API"
        );
        return updated;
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
