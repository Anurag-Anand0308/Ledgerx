package com.ledgerx.unit.common;

import com.ledgerx.common.cache.RedisMetadataCache;
import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import com.ledgerx.common.security.RedisLoginRateLimiter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisNonAuthoritativeTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void cacheHitSkipsDbAndMissLoadsAndEvicts() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        RedisMetadataCache cache = new RedisMetadataCache(redisTemplate, objectMapper);

        when(valueOps.get("ledgerx:merchant:meta:1")).thenReturn("\"Roast Cafe\"");
        AtomicInteger dbCalls = new AtomicInteger();

        String hit = cache.getOrLoad("ledgerx:merchant:meta:1", String.class, Duration.ofMinutes(10), () -> {
            dbCalls.incrementAndGet();
            return "DB";
        });
        assertThat(hit).isEqualTo("Roast Cafe");
        assertThat(dbCalls.get()).isZero();

        when(valueOps.get("ledgerx:merchant:meta:2")).thenReturn(null);
        String miss = cache.getOrLoad("ledgerx:merchant:meta:2", String.class, Duration.ofMinutes(10), () -> {
            dbCalls.incrementAndGet();
            return "DB Cafe";
        });
        assertThat(miss).isEqualTo("DB Cafe");
        assertThat(dbCalls.get()).isEqualTo(1);
        verify(valueOps).set(eq("ledgerx:merchant:meta:2"), eq("\"DB Cafe\""), eq(Duration.ofMinutes(10)));

        cache.evict("ledgerx:merchant:meta:2");
        verify(redisTemplate).delete("ledgerx:merchant:meta:2");
    }

    @Test
    void cacheFallsBackToDbOnRedisOutageAndBlocksWalletBalanceKeys() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        RedisMetadataCache cache = new RedisMetadataCache(redisTemplate, objectMapper);

        when(valueOps.get("ledgerx:merchant:meta:down"))
                .thenThrow(new RedisConnectionFailureException("Redis down"));

        String value = cache.getOrLoad("ledgerx:merchant:meta:down", String.class, Duration.ofMinutes(10), () -> "FROM_PG");
        assertThat(value).isEqualTo("FROM_PG");

        assertThatThrownBy(() -> cache.getOrLoad("ledgerx:wallet:balance:123", String.class, Duration.ofMinutes(1), () -> "0.00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ADR-002");
    }

    @Test
    void rateLimiterBlocksAboveThresholdAndFailsOpenWhenRedisDown() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        RedisLoginRateLimiter limiter = new RedisLoginRateLimiter(redisTemplate);

        when(valueOps.increment("ledgerx:ratelimit:login:alice@example.com")).thenReturn(21L);
        assertThatThrownBy(() -> limiter.checkAllowed("Alice@Example.com"))
                .isInstanceOf(LedgerXException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);

        when(valueOps.increment(any())).thenThrow(new RedisConnectionFailureException("Redis down"));
        assertThatCode(() -> limiter.checkAllowed("bob@example.com")).doesNotThrowAnyException();
    }
}
