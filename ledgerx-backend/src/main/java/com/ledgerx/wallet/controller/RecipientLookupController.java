package com.ledgerx.wallet.controller;

import com.ledgerx.user.dto.RecipientLookupDto;
import com.ledgerx.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lives inside the wallet module so dependency flow remains strictly acyclic (wallet -> user).
 */
@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "Masked P2P recipient lookup")
public class RecipientLookupController {

    private final WalletService walletService;

    public RecipientLookupController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping("/lookup")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Look up a P2P recipient by wallet code, email, or mobile (masked PII only)")
    public RecipientLookupDto lookupRecipient(@RequestParam("identifier") String identifier) {
        return walletService.lookupRecipient(identifier);
    }
}
