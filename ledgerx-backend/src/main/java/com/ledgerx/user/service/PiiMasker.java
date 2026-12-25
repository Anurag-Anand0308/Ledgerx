package com.ledgerx.user.service;

import java.util.Arrays;
import java.util.stream.Collectors;

public final class PiiMasker {

    private PiiMasker() {
    }

    /**
     * Masks personal names for recipient confirmation without exposing full PII.
     * Example: "Priya Verma" -> "P***a V***a", "Aarav" -> "A***v", "Li" -> "L*".
     */
    public static String maskName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "***";
        }
        return Arrays.stream(fullName.trim().split("\\s+"))
                .map(PiiMasker::maskToken)
                .collect(Collectors.joining(" "));
    }

    private static String maskToken(String token) {
        int len = token.length();
        if (len <= 1) {
            return "*";
        }
        if (len == 2) {
            return token.charAt(0) + "*";
        }
        return token.charAt(0) + "***" + token.charAt(len - 1);
    }
}
