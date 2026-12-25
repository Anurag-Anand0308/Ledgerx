package com.ledgerx.auth.service;

import com.ledgerx.auth.dto.AuthResponse;
import com.ledgerx.auth.dto.LoginRequest;
import com.ledgerx.auth.dto.PasswordResetConfirmDto;
import com.ledgerx.auth.dto.PasswordResetRequestDto;
import com.ledgerx.auth.dto.RegisterRequest;
import com.ledgerx.auth.entity.PasswordResetToken;
import com.ledgerx.auth.repository.PasswordResetTokenRepository;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.security.AuthProperties;
import com.ledgerx.common.security.JwtService;
import com.ledgerx.common.security.LoginRateLimiter;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.entity.UserStatus;
import com.ledgerx.user.service.UserService;
import com.ledgerx.wallet.dto.WalletDto;
import com.ledgerx.wallet.service.WalletService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class AuthService {

    public record AuthSessionResult(AuthResponse response, String refreshToken) {
    }

    private final UserService userService;
    private final WalletService walletService;
    private final RefreshTokenService refreshTokenService;
    private final AuthSecurityStateService securityStateService;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordResetDeliveryPort resetDeliveryPort;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final LoginRateLimiter loginRateLimiter;
    private final AuthProperties authProperties;
    private final Clock clock;

    public AuthService(
            UserService userService,
            WalletService walletService,
            RefreshTokenService refreshTokenService,
            AuthSecurityStateService securityStateService,
            PasswordResetTokenRepository passwordResetTokenRepository,
            PasswordResetDeliveryPort resetDeliveryPort,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            LoginRateLimiter loginRateLimiter,
            AuthProperties authProperties,
            Clock clock
    ) {
        this.userService = userService;
        this.walletService = walletService;
        this.refreshTokenService = refreshTokenService;
        this.securityStateService = securityStateService;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.resetDeliveryPort = resetDeliveryPort;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.loginRateLimiter = loginRateLimiter;
        this.authProperties = authProperties;
        this.clock = clock;
    }

    @Transactional
    public AuthSessionResult register(RegisterRequest request) {
        UserRole role = switch (request.accountType()) {
            case CUSTOMER -> UserRole.CUSTOMER;
            case MERCHANT -> UserRole.MERCHANT;
        };

        String passwordHash = passwordEncoder.encode(request.password());
        User user = userService.createUser(
                request.fullName(),
                request.email(),
                request.mobileNumber(),
                passwordHash,
                role
        );

        WalletDto wallet = walletService.createWalletForUser(user.getId());
        String accessToken = jwtService.issueAccessToken(user.getId(), user.getEmail(), user.getRole());
        String refreshToken = refreshTokenService.issueNewSession(user.getId());

        return new AuthSessionResult(
                new AuthResponse(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getRole(),
                        wallet.walletCode(),
                        accessToken,
                        jwtService.accessTokenTtlSeconds()
                ),
                refreshToken
        );
    }

    @Transactional(readOnly = true)
    public AuthSessionResult login(LoginRequest request) {
        loginRateLimiter.checkAllowed(request.email());
        User user = userService.findByEmail(request.email())
                .orElseThrow(() -> new LedgerXException(ErrorCode.UNAUTHORIZED, "Invalid email or password."));

        Instant now = Instant.now(clock);
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new LedgerXException(ErrorCode.FORBIDDEN, "Account is not active.");
        }
        if (user.isTemporarilyLocked(now)) {
            throw new LedgerXException(ErrorCode.ACCOUNT_LOCKED, "Account is temporarily locked due to failed logins.");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            securityStateService.recordFailedLogin(
                    user.getId(),
                    authProperties.maxFailedLoginAttempts(),
                    now.plus(authProperties.lockoutDuration())
            );
            throw new LedgerXException(ErrorCode.UNAUTHORIZED, "Invalid email or password.");
        }

        securityStateService.resetFailedLogins(user.getId());
        String walletCode = resolveWalletCodeOrNull(user);
        String accessToken = jwtService.issueAccessToken(user.getId(), user.getEmail(), user.getRole());
        String refreshToken = refreshTokenService.issueNewSession(user.getId());

        return new AuthSessionResult(
                new AuthResponse(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getRole(),
                        walletCode,
                        accessToken,
                        jwtService.accessTokenTtlSeconds()
                ),
                refreshToken
        );
    }

    @Transactional
    public AuthSessionResult refresh(String rawRefreshToken) {
        RefreshTokenService.RotationResult rotated = refreshTokenService.rotate(rawRefreshToken);
        User user = userService.getById(rotated.userId());
        if (user.getStatus() != UserStatus.ACTIVE) {
            refreshTokenService.revokeAllForUser(user.getId());
            throw new LedgerXException(ErrorCode.FORBIDDEN, "Account is not active.");
        }

        String walletCode = resolveWalletCodeOrNull(user);
        String accessToken = jwtService.issueAccessToken(user.getId(), user.getEmail(), user.getRole());

        return new AuthSessionResult(
                new AuthResponse(
                        user.getId(),
                        user.getFullName(),
                        user.getEmail(),
                        user.getRole(),
                        walletCode,
                        accessToken,
                        jwtService.accessTokenTtlSeconds()
                ),
                rotated.newRawToken()
        );
    }

    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeByRawToken(rawRefreshToken);
    }

    @Transactional
    public void requestPasswordReset(PasswordResetRequestDto request) {
        // Always succeed silently to prevent account/email enumeration.
        userService.findByEmail(request.email()).ifPresent(user -> {
            String rawToken = TokenCrypto.generateOpaqueToken();
            String tokenHash = TokenCrypto.sha256Hex(rawToken);
            Instant now = Instant.now(clock);
            PasswordResetToken entity = new PasswordResetToken(
                    UUID.randomUUID(),
                    user.getId(),
                    tokenHash,
                    now.plus(authProperties.passwordResetTtl()),
                    now
            );
            passwordResetTokenRepository.save(entity);
            resetDeliveryPort.sendResetToken(user.getEmail(), rawToken);
        });
    }

    @Transactional
    public void confirmPasswordReset(PasswordResetConfirmDto request) {
        String tokenHash = TokenCrypto.sha256Hex(request.token());
        Instant now = Instant.now(clock);
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new LedgerXException(ErrorCode.UNAUTHORIZED, "Invalid or expired reset token."));

        if (!resetToken.isUsable(now)) {
            throw new LedgerXException(ErrorCode.UNAUTHORIZED, "Invalid or expired reset token.");
        }

        User user = userService.getById(resetToken.getUserId());
        user.updatePasswordHash(passwordEncoder.encode(request.newPassword()), now);
        user.resetFailedLogins(now);
        resetToken.markUsed(now);
        refreshTokenService.revokeAllForUser(user.getId());
    }

    private String resolveWalletCodeOrNull(User user) {
        if (user.getRole() == UserRole.ADMIN) {
            return null;
        }
        return walletService.getMyWallet(user.getId()).walletCode();
    }
}
