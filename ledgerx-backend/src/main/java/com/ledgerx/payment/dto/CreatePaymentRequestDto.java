package com.ledgerx.payment.dto;

import com.ledgerx.common.validation.ValidMoney;
import com.ledgerx.payment.entity.PaymentRequestUsageMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreatePaymentRequestDto(
        @ValidMoney BigDecimal amount,
        @NotNull PaymentRequestUsageMode usageMode,
        @Size(max = 255) String description,
        @Min(5) @Max(10080) Integer expiresInMinutes
) {
}
