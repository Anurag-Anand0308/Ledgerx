package com.ledgerx.transaction.service;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Component
public class TransactionReferenceGenerator {

    private static final String PREFIX = "LDX-TX-";
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final int SUFFIX_LENGTH = 8;

    private final SecureRandom secureRandom = new SecureRandom();
    private final Clock clock;

    public TransactionReferenceGenerator(Clock clock) {
        this.clock = clock;
    }

    public String generate() {
        String datePart = LocalDate.now(clock.withZone(ZoneOffset.UTC)).format(DATE_FORMAT);
        StringBuilder sb = new StringBuilder(PREFIX.length() + datePart.length() + 1 + SUFFIX_LENGTH);
        sb.append(PREFIX).append(datePart).append('-');
        for (int i = 0; i < SUFFIX_LENGTH; i++) {
            sb.append(ALPHABET[secureRandom.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
