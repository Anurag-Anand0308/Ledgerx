package com.ledgerx.common.cache;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Non-authoritative read cache port (ADR-002).
 * NEVER use this interface to store or serve wallet balances.
 */
public interface MetadataCachePort {

    <T> T getOrLoad(String key, Class<T> type, Duration ttl, Supplier<T> dbLoader);

    void evict(String key);
}
