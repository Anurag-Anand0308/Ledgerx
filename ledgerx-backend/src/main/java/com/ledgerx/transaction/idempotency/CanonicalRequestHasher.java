package com.ledgerx.transaction.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic SHA-256 hashing over canonical key-sorted fields so equivalent requests
 * produce identical hashes and payload mismatches are rejected with 422 (FR-09).
 */
public final class CanonicalRequestHasher {

    private CanonicalRequestHasher() {
    }

    public static String hash(Map<String, String> canonicalFields) {
        TreeMap<String, String> sorted = new TreeMap<>(canonicalFields);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            String value = entry.getValue() == null ? "<NULL>" : entry.getValue();
            sb.append(entry.getKey()).append('=').append(value.length()).append(':').append(value).append(';');
        }
        return sha256Hex(sb.toString());
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
