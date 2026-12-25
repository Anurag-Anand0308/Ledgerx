package com.ledgerx.ledger.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.ledger.entity.LedgerAccount;
import com.ledgerx.ledger.entity.LedgerAccountType;
import com.ledgerx.ledger.repository.LedgerAccountRepository;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class LedgerAccountService {

    public static final String SYS_DEPOSIT_CLEARING = "SYS_DEPOSIT_CLEARING";
    public static final String SYS_WITHDRAWAL_CLEARING = "SYS_WITHDRAWAL_CLEARING";
    private static final String INR = "INR";

    private final LedgerAccountRepository ledgerAccountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    public LedgerAccountService(
            LedgerAccountRepository ledgerAccountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            Clock clock
    ) {
        this.ledgerAccountRepository = ledgerAccountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    @Transactional
    public LedgerAccount createWalletAccount(UUID walletId, String walletCode, LedgerAccountType accountType) {
        if (accountType == LedgerAccountType.SYSTEM_CLEARING) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Wallet ledger account cannot be SYSTEM_CLEARING.");
        }
        if (ledgerAccountRepository.existsByWalletId(walletId)) {
            throw new LedgerXException(ErrorCode.DUPLICATE_RESOURCE, "Ledger account already exists for wallet.");
        }
        LedgerAccount account = new LedgerAccount(
                UUID.randomUUID(),
                "ACC-" + walletCode,
                accountType,
                walletId,
                INR,
                Instant.now(clock)
        );
        return ledgerAccountRepository.save(account);
    }

    @Transactional(readOnly = true)
    public LedgerAccount getByWalletId(UUID walletId) {
        return ledgerAccountRepository.findByWalletId(walletId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Ledger account not found for wallet."));
    }

    @Transactional(readOnly = true)
    public LedgerAccount getClearingAccount(String accountCode) {
        return ledgerAccountRepository.findByAccountCode(accountCode)
                .orElseThrow(() -> new LedgerXException(ErrorCode.INTERNAL_ERROR, "System clearing account missing: " + accountCode));
    }

    @Transactional(readOnly = true)
    public BigDecimal deriveWalletBalance(UUID ledgerAccountId) {
        BigDecimal balance = ledgerEntryRepository.deriveLiabilityBalance(ledgerAccountId);
        return balance == null ? MoneyUtils.ZERO : MoneyUtils.normalize(balance);
    }
}
