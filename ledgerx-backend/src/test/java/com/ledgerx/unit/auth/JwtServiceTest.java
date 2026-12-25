package com.ledgerx.unit.auth;

import com.ledgerx.common.security.AuthProperties;
import com.ledgerx.common.security.AuthenticatedUser;
import com.ledgerx.common.security.JwtService;
import com.ledgerx.user.entity.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-jwt-secret-key-must-be-at-least-32-bytes-long!!";
    private static final Instant START = Instant.parse("2026-12-25T10:00:00Z");

    private AuthProperties props() {
        return new AuthProperties(
                TEST_SECRET,
                "ledgerx",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                Duration.ofMinutes(30),
                false,
                10,
                5,
                Duration.ofMinutes(15),
                List.of("http://localhost:5173"),
                new AuthProperties.AdminBootstrap(false, "", "", "", "")
        );
    }

    @Test
    void issuesAndValidatesJwtWithinTtlAndRejectsAfterExpiry() {
        Clock issueClock = Clock.fixed(START, ZoneOffset.UTC);
        JwtService issuer = new JwtService(props(), issueClock);
        UUID userId = UUID.randomUUID();

        String token = issuer.issueAccessToken(userId, "alice@example.com", UserRole.CUSTOMER);

        Optional<AuthenticatedUser> valid = issuer.parseAndValidate(token);
        assertThat(valid).isPresent();
        assertThat(valid.get().userId()).isEqualTo(userId);
        assertThat(valid.get().role()).isEqualTo(UserRole.CUSTOMER);

        JwtService afterExpiry = new JwtService(props(), Clock.fixed(START.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));
        assertThat(afterExpiry.parseAndValidate(token)).isEmpty();
        assertThat(issuer.parseAndValidate(token + "tampered")).isEmpty();
    }

    @Test
    void rejectsShortJwtSecretOnStartup() {
        AuthProperties weak = new AuthProperties(
                "too-short",
                "ledgerx",
                Duration.ofMinutes(15),
                Duration.ofDays(7),
                Duration.ofMinutes(30),
                false,
                10,
                5,
                Duration.ofMinutes(15),
                List.of("http://localhost:5173"),
                new AuthProperties.AdminBootstrap(false, "", "", "", "")
        );

        assertThatThrownBy(() -> new JwtService(weak, Clock.fixed(START, ZoneOffset.UTC)))
                .isInstanceOf(IllegalStateException.class);
    }
}
