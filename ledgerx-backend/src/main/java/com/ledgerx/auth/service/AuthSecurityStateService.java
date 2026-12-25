package com.ledgerx.auth.service;

import com.ledgerx.auth.repository.RefreshTokenRepository;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Isolated REQUIRES_NEW persistence helpers so security revocations and failed-login
 * lockout counters COMMIT even when the calling method throws 401/423.
 */
@Service
public class AuthSecurityStateService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AuthSecurityStateService(
            RefreshTokenRepository refreshTokenRepository,
            UserRepository userRepository,
            Clock clock
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeFamily(UUID familyId) {
        return refreshTokenRepository.revokeActiveByFamilyId(familyId, Instant.now(clock));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedLogin(UUID userId, int maxAttempts, Instant lockUntil) {
        userRepository.findById(userId).ifPresent(user -> {
            user.recordFailedLogin(maxAttempts, lockUntil, Instant.now(clock));
            userRepository.save(user);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resetFailedLogins(UUID userId) {
        userRepository.findById(userId).ifPresent(user -> {
            user.resetFailedLogins(Instant.now(clock));
            userRepository.save(user);
        });
    }
}
