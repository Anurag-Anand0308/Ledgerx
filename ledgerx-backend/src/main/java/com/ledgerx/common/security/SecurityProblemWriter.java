package com.ledgerx.common.security;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.filter.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;

@Component
public class SecurityProblemWriter implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final Clock clock;

    public SecurityProblemWriter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        write(request, response, ErrorCode.UNAUTHORIZED, "Authentication is required to access this resource.");
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        write(request, response, ErrorCode.FORBIDDEN, "You do not have permission to access this resource.");
    }

    private void write(
            HttpServletRequest request,
            HttpServletResponse response,
            ErrorCode code,
            String detail
    ) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        String body = """
                {
                  "type": "https://ledgerx.local/errors/%s",
                  "title": "%s",
                  "status": %d,
                  "detail": "%s",
                  "instance": "%s",
                  "errorCode": "%s",
                  "requestId": %s,
                  "timestamp": "%s"
                }
                """.formatted(
                escape(code.getSlug()),
                escape(code.getTitle()),
                code.getStatus().value(),
                escape(detail),
                escape(request.getRequestURI()),
                escape(code.name()),
                requestId == null ? "null" : "\"" + escape(requestId) + "\"",
                Instant.now(clock).toString()
        );
        response.getWriter().write(body);
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "")
                .replace("\r", "");
    }
}
