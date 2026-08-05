package com.urlshortener.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The only {@link RedirectCacheService} implementation — always genuinely
 * Redis-backed, in every environment (including this local machine, where
 * Redis simply isn't running). There is no separate "local/in-memory" cache
 * bean; when Redis is unreachable, every method here throws
 * {@link RedirectCacheException}, and it is the caller's job
 * ({@code RedirectService}) to catch that and fall back to PostgreSQL.
 */
@Component
public class RedisRedirectCacheService implements RedirectCacheService {

    private static final String KEY_PREFIX = "short-url:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisRedirectCacheService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<CachedRedirectEntry> find(String shortCode) {
        try {
            String value = redisTemplate.opsForValue().get(key(shortCode));
            if (value == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(value, CachedRedirectEntry.class));
        } catch (DataAccessException e) {
            throw new RedirectCacheException("Redis read failed", e);
        } catch (JsonProcessingException e) {
            // An unreadable cache entry is treated the same as a cache
            // failure — the caller falls back to PostgreSQL either way.
            throw new RedirectCacheException("Cached entry could not be deserialized", e);
        }
    }

    @Override
    public void cacheRedirect(String shortCode, String longUrl, boolean active, Instant expiresAt, Duration ttl) {
        write(shortCode, CachedRedirectEntry.redirect(shortCode, longUrl, active, expiresAt), ttl);
    }

    @Override
    public void cacheNegative(String shortCode, Duration ttl) {
        write(shortCode, CachedRedirectEntry.negative(shortCode), ttl);
    }

    @Override
    public void evict(String shortCode) {
        try {
            redisTemplate.delete(key(shortCode));
        } catch (DataAccessException e) {
            throw new RedirectCacheException("Redis eviction failed", e);
        }
    }

    private void write(String shortCode, CachedRedirectEntry entry, Duration ttl) {
        try {
            String value = objectMapper.writeValueAsString(entry);
            redisTemplate.opsForValue().set(key(shortCode), value, ttl);
        } catch (DataAccessException e) {
            throw new RedirectCacheException("Redis write failed", e);
        } catch (JsonProcessingException e) {
            throw new RedirectCacheException("Cache entry could not be serialized", e);
        }
    }

    private String key(String shortCode) {
        return KEY_PREFIX + shortCode;
    }
}
