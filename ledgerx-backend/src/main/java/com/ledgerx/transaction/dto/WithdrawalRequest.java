package com.ledgerx.transaction.dto;

import com.ledgerx.common.validation.ValidMoney;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record WithdrawalRequest(
        @NotNull @ValidMoney BigDecimal amount,
        @NotBlank @Size(min = 4, max = 64) String destinationReference,
        @Size(max = 255) String description
) {
}
