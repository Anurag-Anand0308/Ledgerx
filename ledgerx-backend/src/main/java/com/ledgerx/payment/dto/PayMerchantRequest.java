package com.ledgerx.payment.dto;

import com.ledgerx.common.validation.ValidMoney;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PayMerchantRequest(
        @NotBlank @Size(min = 16, max = 64) String qrToken,
        @NotNull @ValidMoney BigDecimal amount,
        @Size(max = 255) String description
) {
}
