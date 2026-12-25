package com.ledgerx.transaction.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.dto.TransferRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transfers")
@Tag(name = "P2P Transfers", description = "Atomic peer-to-peer wallet transfers")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Transfer INR atomically from caller's wallet to recipient wallet code")
    public ResponseEntity<TransactionResponseDto> transfer(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody TransferRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(transferService.transfer(currentUser.userId(), request));
    }
}
