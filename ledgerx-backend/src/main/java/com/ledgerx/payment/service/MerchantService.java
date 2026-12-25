package com.ledgerx.payment.service;

import com.ledgerx.audit.service.AuditLogService;
import com.ledgerx.common.cache.MetadataCachePort;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.payment.dto.CreateMerchantProfileRequest;
import com.ledgerx.payment.dto.MerchantDto;
import com.ledgerx.payment.entity.Merchant;
import com.ledgerx.payment.entity.MerchantApprovalStatus;
import com.ledgerx.payment.repository.MerchantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class MerchantService {

    private static final String CACHE_PREFIX = "ledgerx:merchant:meta:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final char[] ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private final SecureRandom secureRandom = new SecureRandom();

    private final MerchantRepository merchantRepository;
    private final AuditLogService auditLogService;
    private final MetadataCachePort metadataCache;
    private final Clock clock;

    public MerchantService(
            MerchantRepository merchantRepository,
            AuditLogService auditLogService,
            MetadataCachePort metadataCache,
            Clock clock
    ) {
        this.merchantRepository = merchantRepository;
        this.auditLogService = auditLogService;
        this.metadataCache = metadataCache;
        this.clock = clock;
    }

    @Transactional
    public MerchantDto createProfile(UUID userId, CreateMerchantProfileRequest request) {
        if (merchantRepository.existsByUserId(userId)) {
            throw new LedgerXException(ErrorCode.DUPLICATE_RESOURCE, "Merchant profile already exists.");
        }
        Instant now = Instant.now(clock);
        Merchant merchant = merchantRepository.save(new Merchant(
                UUID.randomUUID(),
                generateCode("LDX-M-", 8),
                userId,
                request.businessName().trim(),
                request.businessCategory().trim(),
                now
        ));
        return toDto(merchant);
    }

    @Transactional(readOnly = true)
    public MerchantDto getMyProfile(UUID userId) {
        return metadataCache.getOrLoad(
                CACHE_PREFIX + userId,
                MerchantDto.class,
                CACHE_TTL,
                () -> {
                    Merchant merchant = merchantRepository.findByUserId(userId)
                            .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant profile not found."));
                    return toDto(merchant);
                }
        );
    }

    @Transactional(readOnly = true)
    public Merchant requireActiveMerchantByUserId(UUID userId) {
        Merchant merchant = merchantRepository.findByUserId(userId)
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant profile not found. Complete onboarding first."));
        if (merchant.getApprovalStatus() != MerchantApprovalStatus.ACTIVE) {
            throw new LedgerXException(ErrorCode.FORBIDDEN, "Merchant account is not approved to accept payments.");
        }
        return merchant;
    }

    @Transactional
    public MerchantDto approveMerchant(UUID adminUserId, String merchantCode, String reason) {
        Merchant merchant = merchantRepository.findByMerchantCode(merchantCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant not found."));
        String before = merchant.getApprovalStatus().name();
        merchant.approve(adminUserId, Instant.now(clock));
        metadataCache.evict(CACHE_PREFIX + merchant.getUserId());
        auditLogService.record(
                adminUserId, "ADMIN", "MERCHANT_APPROVED", "MERCHANT", merchant.getId(),
                Map.of("approvalStatus", before),
                Map.of("approvalStatus", merchant.getApprovalStatus().name()),
                reason
        );
        return toDto(merchant);
    }

    @Transactional
    public MerchantDto suspendMerchant(UUID adminUserId, String merchantCode, String reason) {
        Merchant merchant = merchantRepository.findByMerchantCode(merchantCode.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Merchant not found."));
        String before = merchant.getApprovalStatus().name();
        merchant.suspend(Instant.now(clock));
        metadataCache.evict(CACHE_PREFIX + merchant.getUserId());
        auditLogService.record(
                adminUserId, "ADMIN", "MERCHANT_SUSPENDED", "MERCHANT", merchant.getId(),
                Map.of("approvalStatus", before),
                Map.of("approvalStatus", merchant.getApprovalStatus().name()),
                reason
        );
        return toDto(merchant);
    }

    public MerchantDto toDto(Merchant m) {
        return new MerchantDto(
                m.getMerchantCode(),
                m.getBusinessName(),
                m.getBusinessCategory(),
                m.getApprovalStatus(),
                m.getApprovedAt(),
                m.getCreatedAt()
        );
    }

    private String generateCode(String prefix, int len) {
        StringBuilder sb = new StringBuilder(prefix);
        for (int i = 0; i < len; i++) {
            sb.append(ALPHABET[secureRandom.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
