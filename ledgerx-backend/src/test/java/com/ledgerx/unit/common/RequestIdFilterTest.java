package com.ledgerx.unit.common;

import com.ledgerx.common.filter.RequestIdFilter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    void preservesValidIncomingRequestIdAndClearsMdc() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/wallets/me");
        request.addHeader(RequestIdFilter.HEADER_NAME, "client-req-123_abc.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> observedMdc = new AtomicReference<>();
        FilterChain chain = (req, res) -> observedMdc.set(MDC.get(RequestIdFilter.MDC_KEY));

        filter.doFilter(request, response, chain);

        assertThat(observedMdc.get()).isEqualTo("client-req-123_abc.1");
        assertThat(response.getHeader(RequestIdFilter.HEADER_NAME)).isEqualTo("client-req-123_abc.1");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesUnsafeIncomingHeaderWithGeneratedUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/wallets/me");
        request.addHeader(RequestIdFilter.HEADER_NAME, "bad\r\ninjected-header");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
        });

        String generated = response.getHeader(RequestIdFilter.HEADER_NAME);
        assertThat(generated).isNotNull().matches("^[0-9a-f-]{36}$");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void clearsMdcEvenWhenDownstreamThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/transfers");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNotNull();
            throw new RuntimeException("boom");
        })).hasMessage("boom");

        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }
}
