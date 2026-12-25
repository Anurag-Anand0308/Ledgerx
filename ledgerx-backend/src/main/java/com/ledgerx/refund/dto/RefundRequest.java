package com.ledgerx.refund.dto;

import com.ledgerx.common.validation.ValidMoney;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record RefundRequest(
        @NotBlank @Size(min = 8, max = 40) String originalTransactionReference,
        @NotNull @ValidMoney BigDecimal amount,
        @NotBlank @Size(min = 3, max = 255) String reason
) {
}
