package com.urlshortener.ratelimit;

import com.urlshortener.config.RateLimitProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Fixed-window rate limiter using Redis {@code INCR}/{@code EXPIRE} —
 * deliberately not Bucket4j/Resilience4j (see docs/architecture-decisions.md
 * ADR-008/ADR-009: a simple counter is sufficient for this scope, and Redis
 * failures must degrade the same way the redirect cache does: fail open,
 * log, count, never block the request).
 *
 * <p>The Redis key is derived from a one-way hash of the client IP, never
 * the raw IP itself, so no raw IP is ever stored in Redis even transiently.
 * Unlike {@code VisitorHashService}, no daily-rotating salt is used here —
 * the key only needs to be stable within a single rate-limit window, and
 * rate-limiting is not a privacy-sensitive identification concern the way
 * analytics visitor identification is.
 */
@Component
public class RedisRateLimitService implements RateLimitService {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimitService.class);
    private static final String KEY_PREFIX = "rate-limit:create:";

    private final StringRedisTemplate redisTemplate;
    private final RateLimitProperties properties;
    private final Counter allowedCounter;
    private final Counter rejectedCounter;
    private final Counter errorCounter;

    public RedisRateLimitService(StringRedisTemplate redisTemplate,
                                  RateLimitProperties properties,
                                  MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.allowedCounter = Counter.builder("rate-limit.allowed").register(meterRegistry);
        this.rejectedCounter = Counter.builder("rate-limit.rejected").register(meterRegistry);
        this.errorCounter = Counter.builder("rate-limit.error").register(meterRegistry);
    }

    @Override
    public RateLimitDecision checkAndRecord(String clientIp) {
        if (!properties.isEnabled()) {
            return RateLimitDecision.permit();
        }

        String key = KEY_PREFIX + hash(clientIp);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                // Expiry is set only when this counter is first created, so
                // it defines a genuine fixed window from the first request
                // rather than being pushed back on every increment.
                redisTemplate.expire(key, properties.getWindow());
            }

            if (count != null && count > properties.getRequestsPerWindow()) {
                rejectedCounter.increment();
                return RateLimitDecision.deny(retryAfterSeconds(key));
            }

            allowedCounter.increment();
            return RateLimitDecision.permit();
        } catch (DataAccessException e) {
            // Fail open: a rate-limiter dependency failure must never block
            // URL creation (see class Javadoc / ADR-008/ADR-009).
            log.warn("Rate limit check failed, failing open [reason={}]", e.getMessage());
            errorCounter.increment();
            return RateLimitDecision.permit();
        }
    }

    private long retryAfterSeconds(String key) {
        Long ttl = redisTemplate.getExpire(key);
        return (ttl != null && ttl > 0) ? ttl : properties.getWindow().toSeconds();
    }

    private String hash(String clientIp) {
        String input = clientIp == null ? "" : clientIp;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hashBytes.length * 2);
            for (byte b : hashBytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is a mandatory JDK algorithm; this should never happen.
            throw new IllegalStateException("SHA-256 MessageDigest not available", e);
        }
    }
}
