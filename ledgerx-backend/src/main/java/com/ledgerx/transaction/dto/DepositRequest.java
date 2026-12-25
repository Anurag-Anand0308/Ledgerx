package com.ledgerx.transaction.dto;

import com.ledgerx.common.validation.ValidMoney;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record DepositRequest(
        @NotNull @ValidMoney BigDecimal amount,
        @Size(max = 255) String description
) {
}
