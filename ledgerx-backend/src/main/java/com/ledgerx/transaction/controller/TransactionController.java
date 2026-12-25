package com.ledgerx.transaction.controller;

import com.ledgerx.common.dto.PageResponse;
import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.ledger.dto.LedgerEntryDto;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.service.TransactionQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions", description = "Transaction history, filtering, details, and ledger audit view")
public class TransactionController {

    private final TransactionQueryService queryService;

    public TransactionController(TransactionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT')")
    @Operation(summary = "View paginated transaction history for the authenticated user's wallet")
    public PageResponse<TransactionResponseDto> listMyTransactions(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(required = false) String reference,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        TransactionQueryService.TransactionFilter filter = new TransactionQueryService.TransactionFilter(
                type, status, fromDate, toDate, minAmount, maxAmount, reference
        );
        return queryService.getMyTransactions(currentUser.userId(), filter, pageable);
    }

    @GetMapping("/export")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT')")
    @Operation(summary = "Export wallet transaction statement as CSV (max 90 days / 10,000 rows, IST formatted)")
    public ResponseEntity<String> exportCsv(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount
    ) {
        if (!"csv".equalsIgnoreCase(format)) {
            throw new com.ledgerx.common.exception.LedgerXException(
                    com.ledgerx.common.exception.ErrorCode.VALIDATION_FAILED,
                    "Only format=csv is currently supported."
            );
        }
        TransactionQueryService.TransactionFilter filter = new TransactionQueryService.TransactionFilter(
                type, status, fromDate, toDate, minAmount, maxAmount, null
        );
        String csv = queryService.exportMyTransactionsCsv(currentUser.userId(), filter);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ledgerx-statement.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @GetMapping("/{reference}")
    @Operation(summary = "View transaction details (participant or ADMIN only)")
    public TransactionResponseDto getByReference(
            @PathVariable String reference,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return queryService.getByReference(reference, currentUser.userId(), currentUser.role());
    }

    @GetMapping("/{reference}/ledger")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "View immutable double-entry ledger lines for a transaction (ADMIN only)")
    public List<LedgerEntryDto> getLedgerEntries(@PathVariable String reference) {
        return queryService.getLedgerEntriesForReference(reference);
    }
}
