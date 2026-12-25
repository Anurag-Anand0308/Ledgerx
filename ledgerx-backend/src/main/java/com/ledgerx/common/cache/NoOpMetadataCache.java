package com.ledgerx.common.cache;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.Supplier;

@Component
@ConditionalOnProperty(name = "ledgerx.redis.enabled", havingValue = "false", matchIfMissing = true)
public class NoOpMetadataCache implements MetadataCachePort {

    @Override
    public <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> dbLoader) {
        return dbLoader.get();
    }

    @Override
    public void evict(String key) {
        // No-op when Redis is disabled.
    }
}
