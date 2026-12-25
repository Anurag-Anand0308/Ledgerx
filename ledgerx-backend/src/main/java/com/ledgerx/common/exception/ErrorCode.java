package com.ledgerx.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "validation-failed", "Validation Failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "unauthorized", "Unauthorized"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "forbidden", "Forbidden"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "resource-not-found", "Resource Not Found"),
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "account-locked", "Account Locked"),
    SELF_TRANSFER_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "self-transfer-not-allowed", "Self-Transfer Not Allowed"),
    WALLET_FROZEN(HttpStatus.CONFLICT, "wallet-frozen", "Wallet Frozen"),
    WALLET_CLOSED(HttpStatus.CONFLICT, "wallet-closed", "Wallet Closed"),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT, "duplicate-resource", "Duplicate Resource"),
    INSUFFICIENT_FUNDS(HttpStatus.UNPROCESSABLE_CONTENT, "insufficient-funds", "Insufficient Funds"),
    REFUND_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "refund-limit-exceeded", "Refund Limit Exceeded"),
    LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, "limit-exceeded", "Transaction Limit Exceeded"),
    IDEMPOTENCY_KEY_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency-key-mismatch", "Idempotency Key Mismatch"),
    IDEMPOTENCY_REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "idempotency-request-in-progress", "Request In Progress"),
    CONCURRENT_UPDATE_RETRY_EXHAUSTED(HttpStatus.CONFLICT, "concurrent-update-retry-exhausted", "Concurrent Update Conflict"),
    INVALID_TRANSACTION_STATE(HttpStatus.CONFLICT, "invalid-transaction-state", "Invalid Transaction State"),
    GATEWAY_DECLINED(HttpStatus.UNPROCESSABLE_CONTENT, "gateway-declined", "Payment Gateway Declined"),
    PAYMENT_REQUEST_EXPIRED(HttpStatus.GONE, "payment-request-expired", "Payment Request Expired"),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "too-many-requests", "Too Many Requests"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", "Service Unavailable"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Internal Server Error");

    private final HttpStatus status;
    private final String slug;
    private final String title;

    ErrorCode(HttpStatus status, String slug, String title) {
        this.status = status;
        this.slug = slug;
        this.title = title;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getSlug() {
        return slug;
    }

    public String getTitle() {
        return title;
    }
}
