package com.ledgerx.unit.transaction;

import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.service.CsvStatementExporter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CsvStatementExporterTest {

    private final CsvStatementExporter exporter = new CsvStatementExporter();

    @Test
    void neutralizesFormulaInjectionAndFormatsIstTimestamp() {
        assertThat(exporter.sanitizeForFormulaInjection("=SUM(A1:A2)")).isEqualTo("'=SUM(A1:A2)");
        assertThat(exporter.sanitizeForFormulaInjection("+1+1")).isEqualTo("'+1+1");
        assertThat(exporter.sanitizeForFormulaInjection("-cmd")).isEqualTo("'-cmd");
        assertThat(exporter.sanitizeForFormulaInjection("@exec")).isEqualTo("'@exec");
        assertThat(exporter.sanitizeForFormulaInjection("Normal note")).isEqualTo("Normal note");

        UUID src = UUID.randomUUID();
        UUID dst = UUID.randomUUID();
        Transaction tx = new Transaction(
                UUID.randomUUID(),
                "LDX-TX-20261225-CSVTEST1",
                TransactionType.P2P_TRANSFER,
                new BigDecimal("125.50"),
                src, dst, null, null,
                "=HYPERLINK(\"http://evil\"), coffee",
                UUID.randomUUID(),
                Instant.parse("2026-12-25T10:00:00Z") // 15:30:00 IST
        );

        String csv = exporter.export(List.of(tx), Map.of(src, "LDX-W-SRC", dst, "LDX-W-DST"));
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://evil\"\"), coffee\"");
        assertThat(csv).contains("2026-12-25 15:30:00 IST");
        assertThat(csv).contains("125.50");
    }
}
