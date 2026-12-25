package com.ledgerx.common.validation;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MoneyUtils {

    public static final int INR_SCALE = 2;
    public static final BigDecimal ZERO = new BigDecimal("0.00");

    private MoneyUtils() {
    }

    /**
     * Validates strictly positive INR amount with scale &lt;= 2 and normalizes to scale 2
     * without rounding (throws VALIDATION_FAILED if excess precision is present).
     */
    public static BigDecimal requirePositiveInr(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Amount must be greater than 0.");
        }
        if (amount.scale() > INR_SCALE) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Amount cannot have more than 2 decimal places.");
        }
        return amount.setScale(INR_SCALE, RoundingMode.UNNECESSARY);
    }

    /**
     * Normalizes a BigDecimal (including 0.00 balances) to scale 2 without rounding.
     */
    public static BigDecimal normalize(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        return amount.setScale(INR_SCALE, RoundingMode.UNNECESSARY);
    }

    /**
     * Formats monetary amount as an exact 2-decimal plain string (e.g., "250.00") for API responses.
     */
    public static String format(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        return amount.setScale(INR_SCALE, RoundingMode.UNNECESSARY).toPlainString();
    }
}
