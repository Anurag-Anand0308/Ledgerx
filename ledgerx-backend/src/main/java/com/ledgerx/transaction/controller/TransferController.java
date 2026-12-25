package com.ledgerx.transaction.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.transaction.dto.TransferRequest;
import com.ledgerx.transaction.idempotency.IdempotencyService;
import com.ledgerx.transaction.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/transfers")
@Tag(name = "P2P Transfers", description = "Atomic, idempotent peer-to-peer wallet transfers")
public class TransferController {

    private final TransferService transferService;
    private final IdempotencyService idempotencyService;

    public TransferController(TransferService transferService, IdempotencyService idempotencyService) {
        this.transferService = transferService;
        this.idempotencyService = idempotencyService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Transfer INR atomically from caller's wallet to recipient wallet code (idempotent)")
    public ResponseEntity<String> transfer(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(name = IdempotencyService.HEADER_NAME, required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request
    ) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("recipientWalletCode", request.recipientWalletCode().trim().toUpperCase());
        fields.put("amount", MoneyUtils.format(request.amount()));
        fields.put("description", request.description() == null ? null : request.description().trim());

        return idempotencyService.execute(
                currentUser.userId(),
                "POST:/api/v1/transfers",
                idempotencyKey,
                fields,
                "/api/v1/transfers",
                () -> {
                    var dto = transferService.transfer(currentUser.userId(), request);
                    HttpStatus httpStatus = dto.status() == com.ledgerx.transaction.entity.TransactionStatus.PENDING_REVIEW
                            ? HttpStatus.ACCEPTED
                            : HttpStatus.CREATED;
                    return ResponseEntity.status(httpStatus).body(dto);
                }
        );
    }
}
