package com.ledgerx.auth.service;

import com.ledgerx.auth.entity.RefreshToken;
import com.ledgerx.auth.repository.RefreshTokenRepository;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.security.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    public record RotationResult(UUID userId, String newRawToken) {
    }

    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthSecurityStateService securityStateService;
    private final AuthProperties authProperties;
    private final Clock clock;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            AuthSecurityStateService securityStateService,
            AuthProperties authProperties,
            Clock clock
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.securityStateService = securityStateService;
        this.authProperties = authProperties;
        this.clock = clock;
    }

    @Transactional
    public String issueNewSession(UUID userId) {
        return createToken(userId, UUID.randomUUID()).rawToken();
    }

    @Transactional
    public RotationResult rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new LedgerXException(ErrorCode.UNAUTHORIZED, "Refresh token is missing.");
        }

        String hash = TokenCrypto.sha256Hex(rawToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new LedgerXException(ErrorCode.UNAUTHORIZED, "Invalid refresh token."));

        Instant now = Instant.now(clock);

        if (existing.isRevoked()) {
            // Reuse of a rotated/revoked token signals potential theft -> revoke entire family in REQUIRES_NEW!
            securityStateService.revokeFamily(existing.getTokenFamilyId());
            log.warn("Refresh token reuse detected for user {}; revoked token family {}",
                    existing.getUserId(), existing.getTokenFamilyId());
            throw new LedgerXException(ErrorCode.UNAUTHORIZED, "Refresh token has been revoked.");
        }

        if (existing.isExpired(now)) {
            securityStateService.revokeFamily(existing.getTokenFamilyId());
            throw new LedgerXException(ErrorCode.UNAUTHORIZED, "Refresh token has expired.");
        }

        IssuedToken replacement = createToken(existing.getUserId(), existing.getTokenFamilyId());
        existing.markRotated(replacement.entityId(), now);
        return new RotationResult(existing.getUserId(), replacement.rawToken());
    }

    @Transactional
    public void revokeByRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        String hash = TokenCrypto.sha256Hex(rawToken);
        refreshTokenRepository.findByTokenHash(hash)
                .ifPresent(token -> refreshTokenRepository.revokeActiveByFamilyId(
                        token.getTokenFamilyId(), Instant.now(clock)
                ));
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        refreshTokenRepository.revokeActiveByUserId(userId, Instant.now(clock));
    }

    private record IssuedToken(UUID entityId, String rawToken) {
    }

    private IssuedToken createToken(UUID userId, UUID familyId) {
        String rawToken = TokenCrypto.generateOpaqueToken();
        String hash = TokenCrypto.sha256Hex(rawToken);
        Instant now = Instant.now(clock);
        UUID id = UUID.randomUUID();
        RefreshToken entity = new RefreshToken(
                id,
                userId,
                familyId,
                hash,
                now.plus(authProperties.refreshTokenTtl()),
                now
        );
        refreshTokenRepository.save(entity);
        return new IssuedToken(id, rawToken);
    }
}
