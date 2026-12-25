package com.ledgerx.common.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Non-authoritative Redis cache with graceful PostgreSQL fallback on Redis errors (ADR-002).
 * STRICT RULE: Never store wallet balances in Redis.
 */
@Component
@ConditionalOnProperty(name = "ledgerx.redis.enabled", havingValue = "true", matchIfMissing = false)
public class RedisMetadataCache implements MetadataCachePort {

    private static final Logger log = LoggerFactory.getLogger(RedisMetadataCache.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisMetadataCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> dbLoader) {
        rejectBalanceKeys(key);
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return objectMapper.readValue(cached, type);
            }
        } catch (RuntimeException ex) {
            log.warn("Redis cache read failed for key {}; falling back to PostgreSQL", key, ex);
            return dbLoader.get();
        }

        T loaded = dbLoader.get();
        if (loaded != null) {
            try {
                redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(loaded), ttl);
            } catch (RuntimeException ex) {
                log.warn("Redis cache write failed for key {}; continuing with DB result", key, ex);
            }
        }
        return loaded;
    }

    @Override
    public void evict(String key) {
        try {
            redisTemplate.delete(key);
        } catch (RuntimeException ex) {
            log.warn("Redis cache eviction failed for key {}", key, ex);
        }
    }

    private void rejectBalanceKeys(String key) {
        if (key != null && key.toLowerCase().contains("balance")) {
            throw new IllegalArgumentException("ADR-002 violation: Redis must never cache wallet balances.");
        }
    }
}
