package com.ledgerx.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.math.BigDecimal;

public class MoneyValidator implements ConstraintValidator<ValidMoney, BigDecimal> {

    public static final int MAX_SCALE = 2;

    @Override
    public boolean isValid(BigDecimal value, ConstraintValidatorContext context) {
        if (value == null) {
            // Let @NotNull handle nullability so annotations stay composable.
            return true;
        }
        return value.compareTo(BigDecimal.ZERO) > 0 && value.scale() <= MAX_SCALE;
    }
}
