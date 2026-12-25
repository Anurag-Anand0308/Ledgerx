package com.ledgerx.user.service;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.user.dto.UserProfileDto;
import com.ledgerx.user.entity.User;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.mapper.UserMapper;
import com.ledgerx.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final Clock clock;

    public UserService(UserRepository userRepository, UserMapper userMapper, Clock clock) {
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Transactional
    public User createUser(String fullName, String rawEmail, String rawMobile, String passwordHash, UserRole role) {
        String normalizedEmail = normalizeEmail(rawEmail);
        String normalizedMobile = rawMobile.trim();

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new LedgerXException(ErrorCode.DUPLICATE_RESOURCE, "An account with this email already exists.");
        }
        if (userRepository.existsByMobileNumber(normalizedMobile)) {
            throw new LedgerXException(ErrorCode.DUPLICATE_RESOURCE, "An account with this mobile number already exists.");
        }

        Instant now = Instant.now(clock);
        User user = new User(
                UUID.randomUUID(),
                normalizedEmail,
                normalizedMobile,
                fullName.trim(),
                passwordHash,
                role,
                now
        );
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public User getById(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
    }

    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return Optional.empty();
        }
        return userRepository.findByEmailIgnoreCase(normalizeEmail(rawEmail));
    }

    @Transactional(readOnly = true)
    public Optional<User> findByMobile(String rawMobile) {
        if (rawMobile == null || rawMobile.isBlank()) {
            return Optional.empty();
        }
        return userRepository.findByMobileNumber(rawMobile.trim());
    }

    @Transactional(readOnly = true)
    public UserProfileDto getProfile(UUID userId) {
        return userMapper.toProfileDto(getById(userId));
    }

    @Transactional
    public UserProfileDto updateFullName(UUID userId, String fullName) {
        User user = getById(userId);
        user.updateFullName(fullName.trim(), Instant.now(clock));
        return userMapper.toProfileDto(user);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
