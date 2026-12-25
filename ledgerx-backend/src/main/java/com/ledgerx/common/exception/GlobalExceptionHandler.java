package com.ledgerx.common.exception;

import com.ledgerx.common.filter.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String ERROR_TYPE_BASE = "https://ledgerx.local/errors/";

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(LedgerXException.class)
    public org.springframework.http.ResponseEntity<ProblemDetail> handleLedgerXException(
            LedgerXException ex,
            HttpServletRequest request
    ) {
        ErrorCode code = ex.getErrorCode();
        if (code.getStatus().is5xxServerError()) {
            log.error("Server error [{}] on {}: {}", code, request.getRequestURI(), ex.getMessage(), ex);
        } else {
            log.warn("Domain error [{}] on {}: {}", code, request.getRequestURI(), ex.getMessage());
        }
        ProblemDetail problem = buildProblemDetail(code, ex.getMessage(), request);
        ex.getProperties().forEach(problem::setProperty);

        org.springframework.http.ResponseEntity.BodyBuilder builder =
                org.springframework.http.ResponseEntity.status(code.getStatus());
        if (code == ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS) {
            builder.header("Retry-After", "1");
        }
        return builder.body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        ProblemDetail problem = buildProblemDetail(
                ErrorCode.VALIDATION_FAILED,
                "Request validation failed.",
                request
        );
        problem.setProperty("fieldErrors", fieldErrors);
        return problem;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v ->
                fieldErrors.putIfAbsent(v.getPropertyPath().toString(), v.getMessage())
        );
        ProblemDetail problem = buildProblemDetail(
                ErrorCode.VALIDATION_FAILED,
                "Request parameter validation failed.",
                request
        );
        problem.setProperty("fieldErrors", fieldErrors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleMalformedBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
        log.warn("Malformed request body on {}", request.getRequestURI());
        return buildProblemDetail(
                ErrorCode.VALIDATION_FAILED,
                "Malformed JSON request body or invalid field format.",
                request
        );
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    public ProblemDetail handleDatabaseUnavailable(Exception ex, HttpServletRequest request) {
        log.error("Database unavailable on {}", request.getRequestURI(), ex);
        return buildProblemDetail(
                ErrorCode.SERVICE_UNAVAILABLE,
                "Service is temporarily unavailable. Please retry shortly.",
                request
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        // Handles method-level @PreAuthorize denials (AuthorizationDeniedException) before the catch-all Exception handler.
        log.warn("Access denied on {}", request.getRequestURI());
        return buildProblemDetail(
                ErrorCode.FORBIDDEN,
                "You do not have permission to access this resource.",
                request
        );
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthenticationException(AuthenticationException ex, HttpServletRequest request) {
        log.warn("Authentication failure on {}", request.getRequestURI());
        return buildProblemDetail(
                ErrorCode.UNAUTHORIZED,
                "Authentication is required to access this resource.",
                request
        );
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpectedException(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {}", request.getRequestURI(), ex);
        return buildProblemDetail(
                ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred.",
                request
        );
    }

    private ProblemDetail buildProblemDetail(ErrorCode code, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.getStatus(), detail);
        problem.setType(URI.create(ERROR_TYPE_BASE + code.getSlug()));
        problem.setTitle(code.getTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", code.name());
        problem.setProperty("requestId", MDC.get(RequestIdFilter.MDC_KEY));
        problem.setProperty("timestamp", Instant.now(clock).toString());
        return problem;
    }
}
