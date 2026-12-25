package com.ledgerx.transaction.service;

import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.transaction.entity.Transaction;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Generates RFC-4180 CSV statements formatted in IST (Asia/Kolkata) with
 * spreadsheet formula-injection neutralization (prefixes =, +, -, @, \t, \r with ').
 */
@Component
public class CsvStatementExporter {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter IST_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z").withZone(IST);
    private static final String HEADER =
            "Reference,Type,Status,Amount (INR),Currency,Source Wallet,Target Wallet,Description,Created At (IST),Completed At (IST)\n";

    public String export(List<Transaction> transactions, Map<UUID, String> walletCodes) {
        StringBuilder sb = new StringBuilder(HEADER);
        for (Transaction tx : transactions) {
            sb.append(cell(tx.getReference())).append(',')
              .append(cell(tx.getType().name())).append(',')
              .append(cell(tx.getStatus().name())).append(',')
              .append(cell(MoneyUtils.format(tx.getAmount()))).append(',')
              .append(cell(tx.getCurrency())).append(',')
              .append(cell(tx.getSourceWalletId() == null ? "" : walletCodes.getOrDefault(tx.getSourceWalletId(), ""))).append(',')
              .append(cell(tx.getTargetWalletId() == null ? "" : walletCodes.getOrDefault(tx.getTargetWalletId(), ""))).append(',')
              .append(cell(tx.getDescription() == null ? "" : tx.getDescription())).append(',')
              .append(cell(IST_FORMAT.format(tx.getCreatedAt()))).append(',')
              .append(cell(tx.getCompletedAt() == null ? "" : IST_FORMAT.format(tx.getCompletedAt())))
              .append('\n');
        }
        return sb.toString();
    }

    public String sanitizeForFormulaInjection(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + raw;
        }
        return raw;
    }

    private String cell(String raw) {
        String safe = sanitizeForFormulaInjection(raw);
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }
}
