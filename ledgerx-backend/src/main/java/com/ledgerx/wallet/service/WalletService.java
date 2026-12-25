package com.ledgerx.wallet.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.ledger.entity.LedgerAccountType;
import com.ledgerx.ledger.service.LedgerAccountService;
import com.ledgerx.user.dto.RecipientLookupDto;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.PiiMasker;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.mapper.WalletMapper;
import com.ledgerx.wallet.repository.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class WalletService {

    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;

    private final WalletRepository walletRepository;
    private final WalletMapper walletMapper;
    private final WalletCodeGenerator walletCodeGenerator;
    private final UserService userService;
    private final LedgerAccountService ledgerAccountService;
    private final Clock clock;

    public WalletService(
            WalletRepository walletRepository,
            WalletMapper walletMapper,
            WalletCodeGenerator walletCodeGenerator,
            UserService userService,
            LedgerAccountService ledgerAccountService,
            Clock clock
    ) {
        this.walletRepository = walletRepository;
        this.walletMapper = walletMapper;
        this.walletCodeGenerator = walletCodeGenerator;
        this.userService = userService;
        this.ledgerAccountService = ledgerAccountService;
        this.clock = clock;
    }

    @Transactional
    public WalletDto createWalletForUser(UUID userId) {
        if (walletRepository.existsByUserId(userId)) {
            throw new LedgerXException(ErrorCode.DUPLICATE_RESOURCE, "Wallet already exists for this user.");
        }

        User owner = userService.getById(userId);
        LedgerAccountType accountType = owner.getRole() == UserRole.MERCHANT
                ? LedgerAccountType.MERCHANT_WALLET
                : LedgerAccountType.USER_WALLET;

        String walletCode = generateUniqueCode();
        Wallet wallet = walletRepository.save(new Wallet(UUID.randomUUID(), walletCode, userId, Instant.now(clock)));
        ledgerAccountService.createWalletAccount(wallet.getId(), wallet.getWalletCode(), accountType);
        return walletMapper.toDto(wallet);
    }

    @Transactional(readOnly = true)
    public WalletDto getMyWallet(UUID userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Wallet not found."));
        return walletMapper.toDto(wallet);
    }

    /**
     * Enforces ownership authorization (blocks IDOR) unless caller is ADMIN.
     */
    @Transactional(readOnly = true)
    public WalletDto getWalletForViewer(String walletCode, UUID viewerUserId, UserRole viewerRole) {
        Wallet wallet = walletRepository.findByWalletCode(walletCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Wallet not found."));

        boolean isOwner = wallet.getUserId().equals(viewerUserId);
        boolean isAdmin = viewerRole == UserRole.ADMIN;
        if (!isOwner && !isAdmin) {
            throw new LedgerXException(ErrorCode.FORBIDDEN, "You are not authorized to access this wallet.");
        }
        return walletMapper.toDto(wallet);
    }

    /**
     * Looks up a recipient wallet by wallet code, email, or mobile number.
     * Always returns masked PII only (API Spec §2).
     */
    @Transactional(readOnly = true)
    public RecipientLookupDto lookupRecipient(String rawIdentifier) {
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Lookup identifier is required.");
        }
        String identifier = rawIdentifier.trim();

        Optional<Wallet> byCode = walletRepository.findByWalletCode(identifier.toUpperCase());
        if (byCode.isPresent()) {
            Wallet wallet = byCode.get();
            User owner = userService.getById(wallet.getUserId());
            return new RecipientLookupDto(wallet.getWalletCode(), PiiMasker.maskName(owner.getFullName()));
        }

        Optional<User> byEmailOrMobile = identifier.contains("@")
                ? userService.findByEmail(identifier)
                : userService.findByMobile(identifier);

        User owner = byEmailOrMobile
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Recipient not found."));
        Wallet wallet = walletRepository.findByUserId(owner.getId())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Recipient wallet not found."));

        return new RecipientLookupDto(wallet.getWalletCode(), PiiMasker.maskName(owner.getFullName()));
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String candidate = walletCodeGenerator.generate();
            if (!walletRepository.existsByWalletCode(candidate)) {
                return candidate;
            }
        }
        throw new LedgerXException(ErrorCode.INTERNAL_ERROR, "Could not generate a unique wallet identifier.");
    }
}
