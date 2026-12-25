package com.ledgerx.wallet.controller;

import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets")
@Tag(name = "Wallets", description = "Wallet details and balance queries")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'MERCHANT')")
    @Operation(summary = "View the authenticated user's INR wallet")
    public WalletDto getMyWallet(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return walletService.getMyWallet(currentUser.userId());
    }

    @GetMapping("/{walletCode}")
    @Operation(summary = "View a wallet by public code (owner or ADMIN only)")
    public WalletDto getWalletByCode(
            @PathVariable String walletCode,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return walletService.getWalletForViewer(walletCode, currentUser.userId(), currentUser.role());
    }
}
