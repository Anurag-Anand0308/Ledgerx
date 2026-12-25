package com.ledgerx.transaction.idempotency;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.filter.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * PostgreSQL-backed idempotency gate (FR-09, LLD.md §4).
 * Uses atomic INSERT ... ON CONFLICT DO NOTHING so simultaneous identical requests
 * cannot race past an application-level SELECT check (TOCTOU safe).
 */
@Service
public class IdempotencyService {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Duration KEY_TTL = Duration.ofHours(24);
    private static final Pattern VALID_KEY = Pattern.compile("^[A-Za-z0-9._:-]{8,128}$");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IdempotencyService(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public ResponseEntity<String> execute(
            UUID userId,
            String endpoint,
            String rawKey,
            Map<String, String> canonicalRequestFields,
            String requestUri,
            Supplier<ResponseEntity<?>> action
    ) {
        String key = validateKey(rawKey);
        String requestHash = CanonicalRequestHasher.hash(canonicalRequestFields);

        ClaimOutcome claim = claimKey(userId, endpoint, key, requestHash);
        if (claim.type() == ClaimType.REPLAY) {
            return ResponseEntity.status(claim.responseStatus())
                    .contentType(MediaType.parseMediaType(claim.contentType()))
                    .header(REPLAYED_HEADER, "true")
                    .body(claim.responseBody());
        }

        UUID recordId = claim.recordId();
        try {
            ResponseEntity<?> result = action.get();
            String json = objectMapper.writeValueAsString(result.getBody());
            String txRef = extractTxReference(result.getBody());
            markCompleted(recordId, result.getStatusCode().value(), MediaType.APPLICATION_JSON_VALUE, json, txRef);

            return ResponseEntity.status(result.getStatusCode())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json);
        } catch (LedgerXException ex) {
            if (ex.getErrorCode().getStatus().is4xxClientError()) {
                // Deterministic business/client rejection -> cache so retries return identical response.
                String problemJson = serializeProblemDetail(ex, requestUri);
                String txRef = ex.getProperties().get("transactionReference") instanceof String s ? s : null;
                markCompleted(
                        recordId,
                        ex.getErrorCode().getStatus().value(),
                        MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                        problemJson,
                        txRef
                );
                return ResponseEntity.status(ex.getErrorCode().getStatus())
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problemJson);
            }
            releaseInProgressKey(recordId);
            throw ex;
        } catch (RuntimeException ex) {
            // Transient/unexpected failure -> release IN_PROGRESS key so client may safely retry.
            releaseInProgressKey(recordId);
            throw ex;
        }
    }

    public int purgeExpired() {
        return jdbcTemplate.update(
                "DELETE FROM idempotency_keys WHERE expires_at < ?",
                Timestamp.from(Instant.now(clock))
        );
    }

    private ClaimOutcome claimKey(UUID userId, String endpoint, String key, String requestHash) {
        return transactionTemplate.execute(status -> {
            UUID newId = UUID.randomUUID();
            Instant now = Instant.now(clock);
            int inserted = jdbcTemplate.update(
                    """
                    INSERT INTO idempotency_keys
                        (id, user_id, endpoint, idempotency_key, request_hash, status, expires_at, created_at)
                    VALUES (?, ?, ?, ?, ?, 'IN_PROGRESS', ?, ?)
                    ON CONFLICT (user_id, endpoint, idempotency_key) DO NOTHING
                    """,
                    newId,
                    userId,
                    endpoint,
                    key,
                    requestHash,
                    Timestamp.from(now.plus(KEY_TTL)),
                    Timestamp.from(now)
            );

            if (inserted == 1) {
                return ClaimOutcome.claimed(newId);
            }

            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    """
                    SELECT request_hash, status, response_status, response_content_type, response_body::text AS response_body
                    FROM idempotency_keys
                    WHERE user_id = ? AND endpoint = ? AND idempotency_key = ?
                    """,
                    userId, endpoint, key
            );
            if (rows.isEmpty()) {
                throw new LedgerXException(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS, "Please retry shortly.");
            }
            Map<String, Object> existing = rows.getFirst();
            String existingHash = (String) existing.get("request_hash");
            if (!requestHash.equals(existingHash)) {
                throw new LedgerXException(
                        ErrorCode.IDEMPOTENCY_KEY_MISMATCH,
                        "This Idempotency-Key was already used with a different request payload."
                );
            }
            String existingStatus = (String) existing.get("status");
            if ("IN_PROGRESS".equals(existingStatus)) {
                throw new LedgerXException(
                        ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS,
                        "A request with this Idempotency-Key is currently being processed."
                );
            }
            int httpStatus = ((Number) existing.get("response_status")).intValue();
            String contentType = (String) existing.get("response_content_type");
            String body = (String) existing.get("response_body");
            return ClaimOutcome.replay(httpStatus, contentType == null ? MediaType.APPLICATION_JSON_VALUE : contentType, body);
        });
    }

    private void markCompleted(UUID id, int status, String contentType, String jsonBody, String txRef) {
        transactionTemplate.executeWithoutResult(tx -> jdbcTemplate.update(
                """
                UPDATE idempotency_keys
                SET status = 'COMPLETED',
                    response_status = ?,
                    response_content_type = ?,
                    response_body = CAST(? AS jsonb),
                    transaction_ref = ?
                WHERE id = ?
                """,
                status, contentType, jsonBody, txRef, id
        ));
    }

    private void releaseInProgressKey(UUID id) {
        transactionTemplate.executeWithoutResult(tx -> jdbcTemplate.update(
                "DELETE FROM idempotency_keys WHERE id = ? AND status = 'IN_PROGRESS'",
                id
        ));
    }

    private String validateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key header is required.");
        }
        String trimmed = rawKey.trim();
        if (!VALID_KEY.matcher(trimmed).matches()) {
            throw new LedgerXException(
                    ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key must be 8-128 characters using letters, digits, '.', '_', ':', or '-'."
            );
        }
        return trimmed;
    }

    private String extractTxReference(Object body) {
        if (body instanceof com.ledgerx.transaction.dto.TransactionResponseDto dto) {
            return dto.reference();
        }
        return null;
    }

    private String serializeProblemDetail(LedgerXException ex, String requestUri) {
        ErrorCode code = ex.getErrorCode();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "https://ledgerx.local/errors/" + code.getSlug());
        payload.put("title", code.getTitle());
        payload.put("status", code.getStatus().value());
        payload.put("detail", ex.getMessage());
        payload.put("instance", requestUri);
        payload.put("errorCode", code.name());
        payload.put("requestId", MDC.get(RequestIdFilter.MDC_KEY));
        payload.put("timestamp", Instant.now(clock).toString());
        ex.getProperties().forEach(payload::put);
        return objectMapper.writeValueAsString(payload);
    }

    private enum ClaimType {
        CLAIMED, REPLAY
    }

    private record ClaimOutcome(ClaimType type, UUID recordId, int responseStatus, String contentType, String responseBody) {
        static ClaimOutcome claimed(UUID id) {
            return new ClaimOutcome(ClaimType.CLAIMED, id, 0, null, null);
        }

        static ClaimOutcome replay(int status, String contentType, String body) {
            return new ClaimOutcome(ClaimType.REPLAY, null, status, contentType, body);
        }
    }
}
