package com.urlshortener.cache;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Cache-aside abstraction for the redirect hot path. The single
 * implementation ({@link RedisRedirectCacheService}) is always Redis-backed
 * — there is no separate in-memory fallback implementation. Graceful
 * degradation happens by catching {@link RedirectCacheException} at the call
 * site (see {@code RedirectService}) and falling back to PostgreSQL, exactly
 * as would happen in production if Redis genuinely failed.
 */
public interface RedirectCacheService {

    /**
     * @throws RedirectCacheException if the cache could not be read
     */
    Optional<CachedRedirectEntry> find(String shortCode);

    /**
     * @throws RedirectCacheException if the cache could not be written
     */
    void cacheRedirect(String shortCode, String longUrl, boolean active, Instant expiresAt, Duration ttl);

    /**
     * @throws RedirectCacheException if the cache could not be written
     */
    void cacheNegative(String shortCode, Duration ttl);

    /**
     * @throws RedirectCacheException if the cache could not be written
     */
    void evict(String shortCode);
}
