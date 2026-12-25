package com.ledgerx.unit.common;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.common.validation.MoneyValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyValidationTest {

    private final MoneyValidator validator = new MoneyValidator();

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "1", "100", "100.5", "100.50", "999999999.99"})
    void validAmountsPassValidator(String raw) {
        assertThat(validator.isValid(new BigDecimal(raw), null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-0.01", "-100.00", "10.123", "10.500", "0.001"})
    void invalidAmountsFailValidator(String raw) {
        assertThat(validator.isValid(new BigDecimal(raw), null)).isFalse();
    }

    @Test
    void nullIsDeferredToNotNullAnnotation() {
        assertThat(validator.isValid(null, null)).isTrue();
    }

    @Test
    void requirePositiveInrNormalizesWithoutRounding() {
        assertThat(MoneyUtils.requirePositiveInr(new BigDecimal("100")))
                .isEqualTo(new BigDecimal("100.00"));
        assertThat(MoneyUtils.requirePositiveInr(new BigDecimal("12.5")))
                .isEqualTo(new BigDecimal("12.50"));
        assertThat(MoneyUtils.format(new BigDecimal("250")))
                .isEqualTo("250.00");
    }

    @Test
    void requirePositiveInrRejectsExcessScaleAndNonPositive() {
        assertThatThrownBy(() -> MoneyUtils.requirePositiveInr(new BigDecimal("10.123")))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> MoneyUtils.requirePositiveInr(BigDecimal.ZERO))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
