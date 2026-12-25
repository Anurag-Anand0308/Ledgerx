package com.ledgerx.common.exception;

import java.util.Collections;
import java.util.Map;

public class LedgerXException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> properties;

    public LedgerXException(ErrorCode errorCode, String message) {
        this(errorCode, message, Collections.emptyMap(), null);
    }

    public LedgerXException(ErrorCode errorCode, String message, Throwable cause) {
        this(errorCode, message, Collections.emptyMap(), cause);
    }

    public LedgerXException(ErrorCode errorCode, String message, Map<String, Object> properties) {
        this(errorCode, message, properties, null);
    }

    public LedgerXException(ErrorCode errorCode, String message, Map<String, Object> properties, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.properties = properties == null ? Collections.emptyMap() : Map.copyOf(properties);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }
}
