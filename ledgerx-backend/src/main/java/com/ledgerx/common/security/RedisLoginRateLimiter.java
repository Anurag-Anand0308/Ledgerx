package com.ledgerx.common.security;

import com.ledgerx.common.exception.ErrorCode;
import com.ledgerx.common.exception.LedgerXException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * Optional Redis login rate limiter (fails open safely on Redis outage so PostgreSQL
 * failed-login lockout remains the authoritative backstop).
 */
@Component
@ConditionalOnProperty(name = "ledgerx.redis.enabled", havingValue = "true", matchIfMissing = false)
public class RedisLoginRateLimiter implements LoginRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisLoginRateLimiter.class);
    private static final long MAX_ATTEMPTS_PER_MINUTE = 20L;
    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final StringRedisTemplate redisTemplate;

    public RedisLoginRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void checkAllowed(String email) {
        String key = "ledgerx:ratelimit:login:" + email.trim().toLowerCase(Locale.ROOT);
        Long count;
        try {
            count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, WINDOW);
            }
        } catch (RuntimeException ex) {
            log.warn("Redis rate limiter unavailable; failing open to DB lockout guard");
            return;
        }
        if (count != null && count > MAX_ATTEMPTS_PER_MINUTE) {
            throw new LedgerXException(
                    ErrorCode.TOO_MANY_REQUESTS,
                    "Too many login attempts. Please wait a minute and try again."
            );
        }
    }
}
