package com.ledgerx.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ClockConfig {

    /**
     * Injectable UTC clock so unit tests can substitute a fixed Clock
     * for deterministic testing of token expiry, daily limits, and reconciliation windows.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
