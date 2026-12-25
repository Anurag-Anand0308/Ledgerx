package com.ledgerx.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateMerchantProfileRequest(
        @NotBlank @Size(min = 2, max = 160) String businessName,
        @NotBlank @Size(min = 2, max = 64) String businessCategory
) {
}
