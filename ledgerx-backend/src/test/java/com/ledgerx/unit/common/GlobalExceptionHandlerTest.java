package com.ledgerx.unit.common;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.GlobalExceptionHandler;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.filter.RequestIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T10:00:00Z");
    private final GlobalExceptionHandler handler =
            new GlobalExceptionHandler(Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void mapsLedgerXExceptionToRfc7807ProblemDetail() {
        MDC.put(RequestIdFilter.MDC_KEY, "req-xyz-1");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/transfers");

        LedgerXException ex = new LedgerXException(
                ErrorCode.INSUFFICIENT_FUNDS,
                "Available balance is insufficient.",
                Map.of("walletCode", "LDX-W-TEST")
        );

        ProblemDetail problem = handler.handleLedgerXException(ex, request).getBody();
        assertThat(problem).isNotNull();

        assertThat(problem.getStatus()).isEqualTo(422);
        assertThat(problem.getTitle()).isEqualTo("Insufficient Funds");
        assertThat(problem.getDetail()).isEqualTo("Available balance is insufficient.");
        assertThat(problem.getInstance().toString()).isEqualTo("/api/v1/transfers");
        assertThat(problem.getProperties())
                .containsEntry("errorCode", "INSUFFICIENT_FUNDS")
                .containsEntry("requestId", "req-xyz-1")
                .containsEntry("timestamp", FIXED_NOW.toString())
                .containsEntry("walletCode", "LDX-W-TEST");
    }

    @Test
    void hidesInternalDetailsOnUnexpectedException() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/wallets/me");

        ProblemDetail problem = handler.handleUnexpectedException(
                new RuntimeException("secret SQL connection string leaked"), request
        );

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).isEqualTo("An unexpected error occurred.");
        assertThat(problem.getDetail()).doesNotContain("secret");
        assertThat(problem.getProperties()).containsEntry("errorCode", "INTERNAL_ERROR");
    }
}
