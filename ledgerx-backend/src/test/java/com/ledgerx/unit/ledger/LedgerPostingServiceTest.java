package com.ledgerx.unit.ledger;

import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.ledger.dto.LedgerLine;
import com.ledgerx.ledger.dto.LedgerPostingCommand;
import com.ledgerx.ledger.entity.EntryType;
import com.ledgerx.ledger.entity.LedgerEntry;
import com.ledgerx.ledger.repository.LedgerEntryRepository;
import com.ledgerx.ledger.service.LedgerPostingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerPostingServiceTest {

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Captor
    private ArgumentCaptor<List<LedgerEntry>> entriesCaptor;

    private LedgerPostingService service() {
        return new LedgerPostingService(
                ledgerEntryRepository,
                Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void postsBalancedDoubleEntrySuccessfully() {
        when(ledgerEntryRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        UUID txId = UUID.randomUUID();
        UUID accA = UUID.randomUUID();
        UUID accB = UUID.randomUUID();

        LedgerPostingCommand cmd = new LedgerPostingCommand(txId, List.of(
                new LedgerLine(accA, EntryType.DEBIT, new BigDecimal("250.00"), "INR", new BigDecimal("750.00"), "P2P out"),
                new LedgerLine(accB, EntryType.CREDIT, new BigDecimal("250"), "INR", new BigDecimal("250.00"), "P2P in")
        ));

        List<LedgerEntry> saved = service().postDoubleEntry(cmd);

        assertThat(saved).hasSize(2);
        verify(ledgerEntryRepository).saveAll(entriesCaptor.capture());
        assertThat(entriesCaptor.getValue())
                .allSatisfy(e -> assertThat(e.getAmount().scale()).isEqualTo(2));
    }

    @Test
    void rejectsUnbalancedPostingWithoutSaving() {
        LedgerPostingCommand cmd = new LedgerPostingCommand(UUID.randomUUID(), List.of(
                new LedgerLine(UUID.randomUUID(), EntryType.DEBIT, new BigDecimal("250.00"), "INR", null, "out"),
                new LedgerLine(UUID.randomUUID(), EntryType.CREDIT, new BigDecimal("249.99"), "INR", null, "in")
        ));

        assertThatThrownBy(() -> service().postDoubleEntry(cmd))
                .isInstanceOf(LedgerXException.class)
                .hasMessageContaining("Ledger imbalance detected");
        verify(ledgerEntryRepository, never()).saveAll(anyList());
    }

    @Test
    void rejectsSingleLineAndNonInrAndExcessScale() {
        LedgerPostingCommand oneLine = new LedgerPostingCommand(UUID.randomUUID(), List.of(
                new LedgerLine(UUID.randomUUID(), EntryType.DEBIT, new BigDecimal("10.00"), "INR", null, "single")
        ));
        assertThatThrownBy(() -> service().postDoubleEntry(oneLine))
                .isInstanceOf(LedgerXException.class);

        LedgerPostingCommand usd = new LedgerPostingCommand(UUID.randomUUID(), List.of(
                new LedgerLine(UUID.randomUUID(), EntryType.DEBIT, new BigDecimal("10.00"), "USD", null, "usd"),
                new LedgerLine(UUID.randomUUID(), EntryType.CREDIT, new BigDecimal("10.00"), "USD", null, "usd")
        ));
        assertThatThrownBy(() -> service().postDoubleEntry(usd))
                .isInstanceOf(LedgerXException.class);

        LedgerPostingCommand badScale = new LedgerPostingCommand(UUID.randomUUID(), List.of(
                new LedgerLine(UUID.randomUUID(), EntryType.DEBIT, new BigDecimal("10.123"), "INR", null, "bad"),
                new LedgerLine(UUID.randomUUID(), EntryType.CREDIT, new BigDecimal("10.123"), "INR", null, "bad")
        ));
        assertThatThrownBy(() -> service().postDoubleEntry(badScale))
                .isInstanceOf(LedgerXException.class);
    }
}
