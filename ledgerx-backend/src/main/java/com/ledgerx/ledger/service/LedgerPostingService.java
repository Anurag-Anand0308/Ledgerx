package com.ledgerx.ledger.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.ledger.dto.LedgerEntryDto;
import com.ledgerx.ledger.dto.LedgerLine;
import com.ledgerx.ledger.dto.LedgerPostingCommand;
import com.ledgerx.ledger.entity.EntryType;
import com.ledgerx.ledger.entity.LedgerEntry;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class LedgerPostingService {

    private static final String INR = "INR";

    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    public LedgerPostingService(LedgerEntryRepository ledgerEntryRepository, Clock clock) {
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.clock = clock;
    }

    /**
     * Posts balanced double-entry ledger lines inside the caller's active DB transaction.
     * Propagation.MANDATORY fails loudly if called outside @Transactional, guaranteeing
     * ledger entries and wallet balance updates always commit or roll back atomically.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<LedgerEntry> postDoubleEntry(LedgerPostingCommand command) {
        if (command == null || command.transactionId() == null) {
            throw new LedgerXException(ErrorCode.INTERNAL_ERROR, "Ledger posting requires a transaction ID.");
        }
        List<LedgerLine> lines = command.lines();
        if (lines == null || lines.size() < 2) {
            throw new LedgerXException(ErrorCode.INTERNAL_ERROR, "Double-entry posting requires at least 2 lines.");
        }

        BigDecimal debitTotal = MoneyUtils.ZERO;
        BigDecimal creditTotal = MoneyUtils.ZERO;
        Instant now = Instant.now(clock);
        List<LedgerEntry> entries = new ArrayList<>(lines.size());

        for (LedgerLine line : lines) {
            if (line.ledgerAccountId() == null || line.entryType() == null) {
                throw new LedgerXException(ErrorCode.INTERNAL_ERROR, "Ledger line missing account ID or entry type.");
            }
            if (!INR.equals(line.currency())) {
                throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Only INR currency is supported.");
            }
            BigDecimal normalized = MoneyUtils.requirePositiveInr(line.amount());
            if (line.entryType() == EntryType.DEBIT) {
                debitTotal = debitTotal.add(normalized);
            } else {
                creditTotal = creditTotal.add(normalized);
            }
            entries.add(new LedgerEntry(
                    UUID.randomUUID(),
                    command.transactionId(),
                    line.ledgerAccountId(),
                    line.entryType(),
                    normalized,
                    line.currency(),
                    line.balanceAfter() == null ? null : MoneyUtils.normalize(line.balanceAfter()),
                    line.description(),
                    now
            ));
        }

        if (debitTotal.compareTo(creditTotal) != 0) {
            throw new LedgerXException(
                    ErrorCode.INTERNAL_ERROR,
                    "Ledger imbalance detected: debits (%s) != credits (%s)"
                            .formatted(debitTotal.toPlainString(), creditTotal.toPlainString())
            );
        }

        return ledgerEntryRepository.saveAll(entries);
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryDto> getEntriesForTransaction(UUID transactionId) {
        return ledgerEntryRepository.findByTransactionIdOrderByCreatedAtAsc(transactionId).stream()
                .map(e -> new LedgerEntryDto(
                        e.getId(),
                        e.getTransactionId(),
                        e.getLedgerAccountId(),
                        e.getEntryType(),
                        MoneyUtils.format(e.getAmount()),
                        e.getCurrency(),
                        MoneyUtils.format(e.getBalanceAfter()),
                        e.getDescription(),
                        e.getCreatedAt()
                ))
                .toList();
    }
}
