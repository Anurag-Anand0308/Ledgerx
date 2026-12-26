package com.ledgerx.transaction.service;

import com.ledgerx.common.dto.PageResponse;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.validation.MoneyUtils;
import com.ledgerx.ledger.dto.LedgerEntryDto;
import com.ledgerx.ledger.service.LedgerPostingService;
import com.ledgerx.transaction.dto.TransactionResponseDto;
import com.ledgerx.transaction.entity.Transaction;
import com.ledgerx.transaction.entity.TransactionStatus;
import com.ledgerx.transaction.entity.TransactionType;
import com.ledgerx.transaction.repository.TransactionRepository;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.wallet.entity.Wallet;
import com.ledgerx.wallet.service.WalletMutationService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class TransactionQueryService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_ROWS = 10_000;
    private static final long MAX_EXPORT_DAYS = 90;
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "amount", "status", "type");

    private final TransactionRepository transactionRepository;
    private final WalletMutationService walletMutationService;
    private final LedgerPostingService ledgerPostingService;
    private final CsvStatementExporter csvStatementExporter;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public TransactionQueryService(
            TransactionRepository transactionRepository,
            WalletMutationService walletMutationService,
            LedgerPostingService ledgerPostingService,
            CsvStatementExporter csvStatementExporter,
            JdbcTemplate jdbcTemplate,
            Clock clock
    ) {
        this.transactionRepository = transactionRepository;
        this.walletMutationService = walletMutationService;
        this.ledgerPostingService = ledgerPostingService;
        this.csvStatementExporter = csvStatementExporter;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public record TransactionFilter(
            TransactionType type,
            TransactionStatus status,
            Instant fromDate,
            Instant toDate,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            String reference
    ) {
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponseDto> getMyTransactions(
            UUID userId,
            TransactionFilter filter,
            Pageable pageable
    ) {
        Wallet myWallet = walletMutationService.getReadOnlyByUserId(userId);
        Pageable safePageable = sanitizePageable(pageable);

        Specification<Transaction> spec = buildSpec(myWallet.getId(), filter);
        Page<Transaction> page = transactionRepository.findAll(spec, safePageable);

        Map<UUID, String> codeMap = resolveWalletCodes(page.getContent());
        Map<UUID, String> nameMap = resolveWalletDisplayNames(page.getContent());
        return PageResponse.from(page, tx -> toDto(tx, codeMap, nameMap));
    }

    @Transactional(readOnly = true)
    public TransactionResponseDto getByReference(String reference, UUID viewerUserId, UserRole viewerRole) {
        Transaction tx = transactionRepository.findByReference(reference.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));

        if (viewerRole != UserRole.ADMIN) {
            Wallet viewerWallet = walletMutationService.getReadOnlyByUserId(viewerUserId);
            boolean isParticipant = viewerWallet.getId().equals(tx.getSourceWalletId())
                    || viewerWallet.getId().equals(tx.getTargetWalletId());
            if (!isParticipant) {
                throw new LedgerXException(ErrorCode.FORBIDDEN, "You are not authorized to view this transaction.");
            }
        }

        Map<UUID, String> codeMap = resolveWalletCodes(List.of(tx));
        Map<UUID, String> nameMap = resolveWalletDisplayNames(List.of(tx));
        return toDto(tx, codeMap, nameMap);
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryDto> getLedgerEntriesForReference(String reference) {
        Transaction tx = transactionRepository.findByReference(reference.trim().toUpperCase())
                .orElseThrow(() -> new LedgerXException(ErrorCode.RESOURCE_NOT_FOUND, "Transaction not found."));
        return ledgerPostingService.getEntriesForTransaction(tx.getId());
    }

    @Transactional(readOnly = true)
    public String exportMyTransactionsCsv(UUID userId, TransactionFilter filter) {
        Instant now = Instant.now(clock);
        Instant effectiveFrom = (filter != null && filter.fromDate() != null)
                ? filter.fromDate()
                : now.minus(Duration.ofDays(MAX_EXPORT_DAYS));
        Instant effectiveTo = (filter != null && filter.toDate() != null)
                ? filter.toDate()
                : now;

        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "fromDate must not be after toDate.");
        }
        if (Duration.between(effectiveFrom, effectiveTo).toDays() > MAX_EXPORT_DAYS) {
            throw new LedgerXException(ErrorCode.VALIDATION_FAILED, "Export date range cannot exceed 90 days.");
        }

        Wallet myWallet = walletMutationService.getReadOnlyByUserId(userId);
        TransactionFilter bounded = new TransactionFilter(
                filter == null ? null : filter.type(),
                filter == null ? null : filter.status(),
                effectiveFrom,
                effectiveTo,
                filter == null ? null : filter.minAmount(),
                filter == null ? null : filter.maxAmount(),
                filter == null ? null : filter.reference()
        );
        Pageable cap = PageRequest.of(0, MAX_EXPORT_ROWS, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        List<Transaction> rows = transactionRepository.findAll(buildSpec(myWallet.getId(), bounded), cap).getContent();
        Map<UUID, String> codeMap = resolveWalletCodes(rows);
        return csvStatementExporter.export(rows, codeMap);
    }

    private Specification<Transaction> buildSpec(UUID walletId, TransactionFilter filter) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.or(
                    cb.equal(root.get("sourceWalletId"), walletId),
                    cb.equal(root.get("targetWalletId"), walletId)
            ));

            if (filter != null) {
                if (filter.type() != null) {
                    predicates.add(cb.equal(root.get("type"), filter.type()));
                }
                if (filter.status() != null) {
                    predicates.add(cb.equal(root.get("status"), filter.status()));
                }
                if (filter.fromDate() != null) {
                    predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.fromDate()));
                }
                if (filter.toDate() != null) {
                    predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), filter.toDate()));
                }
                if (filter.minAmount() != null) {
                    predicates.add(cb.greaterThanOrEqualTo(root.get("amount"), filter.minAmount()));
                }
                if (filter.maxAmount() != null) {
                    predicates.add(cb.lessThanOrEqualTo(root.get("amount"), filter.maxAmount()));
                }
                if (filter.reference() != null && !filter.reference().isBlank()) {
                    predicates.add(cb.equal(root.get("reference"), filter.reference().trim().toUpperCase()));
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Pageable sanitizePageable(Pageable pageable) {
        int page = Math.max(0, pageable.getPageNumber());
        int size = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);

        List<Sort.Order> safeOrders = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            if (ALLOWED_SORT_FIELDS.contains(order.getProperty())) {
                safeOrders.add(order);
            }
        }
        Sort safeSort = safeOrders.isEmpty()
                ? Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
                : Sort.by(safeOrders);
        return PageRequest.of(page, size, safeSort);
    }

    private Map<UUID, String> resolveWalletCodes(List<Transaction> transactions) {
        Set<UUID> ids = new HashSet<>();
        for (Transaction tx : transactions) {
            if (tx.getSourceWalletId() != null) {
                ids.add(tx.getSourceWalletId());
            }
            if (tx.getTargetWalletId() != null) {
                ids.add(tx.getTargetWalletId());
            }
        }
        return walletMutationService.getWalletCodesByIds(ids);
    }

    private Map<UUID, String> resolveWalletDisplayNames(List<Transaction> transactions) {
        Set<UUID> ids = new HashSet<>();
        for (Transaction tx : transactions) {
            if (tx.getSourceWalletId() != null) {
                ids.add(tx.getSourceWalletId());
            }
            if (tx.getTargetWalletId() != null) {
                ids.add(tx.getTargetWalletId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        String sql = """
                SELECT w.id, COALESCE(m.business_name, u.full_name) AS display_name
                FROM wallets w
                JOIN users u ON u.id = w.user_id
                LEFT JOIN merchants m ON m.user_id = w.user_id
                WHERE w.id IN (%s)
                """.formatted(placeholders);
        Map<UUID, String> result = new java.util.HashMap<>();
        jdbcTemplate.query(sql, rs -> {
            result.put(rs.getObject("id", UUID.class), rs.getString("display_name"));
        }, ids.toArray());
        return result;
    }

    private TransactionResponseDto toDto(
            Transaction tx,
            Map<UUID, String> codeMap,
            Map<UUID, String> nameMap
    ) {
        return new TransactionResponseDto(
                tx.getReference(),
                tx.getType(),
                tx.getStatus(),
                MoneyUtils.format(tx.getAmount()),
                tx.getCurrency(),
                tx.getSourceWalletId() == null ? null : codeMap.get(tx.getSourceWalletId()),
                tx.getTargetWalletId() == null ? null : codeMap.get(tx.getTargetWalletId()),
                tx.getDescription(),
                null,
                tx.getExternalReference(),
                tx.getFailureCode(),
                tx.getCreatedAt(),
                tx.getCompletedAt(),
                tx.getSourceWalletId() == null ? null : nameMap.get(tx.getSourceWalletId()),
                tx.getTargetWalletId() == null ? null : nameMap.get(tx.getTargetWalletId())
        );
    }
}
