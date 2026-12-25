package com.ledgerx.wallet.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

@Component
public class WalletCodeGenerator {

    private static final String PREFIX = "LDX-W-";
    // Excludes visually ambiguous characters (0, O, 1, I) for human readability.
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 10;

    private final SecureRandom secureRandom = new SecureRandom();

    public String generate() {
        StringBuilder sb = new StringBuilder(PREFIX.length() + CODE_LENGTH);
        sb.append(PREFIX);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET[secureRandom.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
