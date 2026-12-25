package com.ledgerx.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminReasonRequest(
        @NotBlank @Size(min = 3, max = 255) String reason
) {
}
