package com.urlshortener.service;

import com.urlshortener.cache.CachedRedirectEntry;
import com.urlshortener.cache.RedirectCacheException;
import com.urlshortener.cache.RedirectCacheService;
import com.urlshortener.config.RedirectCacheProperties;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Public redirect lookup: cache-aside over PostgreSQL, with Redis strictly
 * as a best-effort accelerator (never the source of truth). Any Redis
 * failure (timeout, connection error, unreadable entry) is caught here and
 * treated as a cache miss — PostgreSQL is always the authoritative fallback.
 * Repository failures are, deliberately, NOT caught here: a database
 * dependency failure must surface as a failure (see
 * {@code GlobalExceptionHandler}), not be silently reported as "not found".
 */
@Service
public class RedirectService {

    private static final Logger log = LoggerFactory.getLogger(RedirectService.class);

    private final RedirectCacheService cacheService;
    private final ShortUrlRepository repository;
    private final Clock clock;
    private final ClickEventPublisher clickEventPublisher;
    private final RedirectCacheProperties cacheProperties;
    private final Counter cacheHitCounter;
    private final Counter cacheMissCounter;
    private final Counter cacheErrorCounter;
    private final Timer redirectTimer;

    public RedirectService(RedirectCacheService cacheService,
                            ShortUrlRepository repository,
                            Clock clock,
                            ClickEventPublisher clickEventPublisher,
                            RedirectCacheProperties cacheProperties,
                            MeterRegistry meterRegistry) {
        this.cacheService = cacheService;
        this.repository = repository;
        this.clock = clock;
        this.clickEventPublisher = clickEventPublisher;
        this.cacheProperties = cacheProperties;
        this.cacheHitCounter = Counter.builder("redirect.cache.hit").register(meterRegistry);
        this.cacheMissCounter = Counter.builder("redirect.cache.miss").register(meterRegistry);
        this.cacheErrorCounter = Counter.builder("redirect.cache.error").register(meterRegistry);
        this.redirectTimer = Timer.builder("redirect.latency").register(meterRegistry);
    }

    public RedirectResult getRedirect(String shortCode, RedirectRequestMetadata metadata) {
        return redirectTimer.record(() -> resolve(shortCode, metadata));
    }

    private RedirectResult resolve(String shortCode, RedirectRequestMetadata metadata) {
        Instant now = clock.instant();

        Optional<CachedRedirectEntry> cached = tryReadCache(shortCode);
        if (cached.isPresent()) {
            cacheHitCounter.increment();
            return handleCacheHit(shortCode, cached.get(), now, metadata);
        }

        cacheMissCounter.increment();
        return handleCacheMiss(shortCode, now, metadata);
    }

    private RedirectResult handleCacheHit(String shortCode, CachedRedirectEntry entry, Instant now,
                                           RedirectRequestMetadata metadata) {
        if (entry.type() == CachedRedirectEntry.EntryType.NEGATIVE) {
            return RedirectResult.notFound();
        }
        RedirectResult result = evaluate(entry.longUrl(), entry.active(), entry.expiresAt(), now);
        notifyIfFound(shortCode, result, metadata);
        return result;
    }

    private RedirectResult handleCacheMiss(String shortCode, Instant now, RedirectRequestMetadata metadata) {
        // Repository failures intentionally propagate — see class Javadoc.
        Optional<ShortUrl> entity = repository.findByShortCode(shortCode);

        if (entity.isEmpty()) {
            tryWriteNegativeCache(shortCode);
            return RedirectResult.notFound();
        }

        ShortUrl url = entity.get();
        tryWritePositiveCache(shortCode, url, now);
        RedirectResult result = evaluate(url.getLongUrl(), url.isActive(), url.getExpiresAt(), now);
        notifyIfFound(shortCode, result, metadata);
        return result;
    }

    private RedirectResult evaluate(String longUrl, boolean active, Instant expiresAt, Instant now) {
        if (!active) {
            return RedirectResult.notFound();
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            return RedirectResult.expired();
        }
        return RedirectResult.found(longUrl);
    }

    private void notifyIfFound(String shortCode, RedirectResult result, RedirectRequestMetadata metadata) {
        // Only successful redirects publish a click — unknown, inactive, and
        // expired codes must never record a click event.
        if (result.outcome() == RedirectResult.Outcome.FOUND) {
            clickEventPublisher.publishClick(new ClickEventContext(
                    shortCode, metadata.referrer(), metadata.userAgentFamily(), metadata.clientIp()));
        }
    }

    private Optional<CachedRedirectEntry> tryReadCache(String shortCode) {
        try {
            return cacheService.find(shortCode);
        } catch (RedirectCacheException e) {
            log.warn("Redis cache read unavailable, falling back to database [shortCode={}, reason={}]",
                    shortCode, e.getMessage());
            cacheErrorCounter.increment();
            return Optional.empty();
        }
    }

    private void tryWriteNegativeCache(String shortCode) {
        try {
            cacheService.cacheNegative(shortCode, cacheProperties.getNegativeTtl());
        } catch (RedirectCacheException e) {
            log.warn("Redis negative-cache write failed [shortCode={}, reason={}]", shortCode, e.getMessage());
            cacheErrorCounter.increment();
        }
    }

    private void tryWritePositiveCache(String shortCode, ShortUrl url, Instant now) {
        Duration ttl = boundedTtl(url.getExpiresAt(), now);
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            cacheService.cacheRedirect(shortCode, url.getLongUrl(), url.isActive(), url.getExpiresAt(), ttl);
        } catch (RedirectCacheException e) {
            log.warn("Redis cache write failed [shortCode={}, reason={}]", shortCode, e.getMessage());
            cacheErrorCounter.increment();
        }
    }

    private Duration boundedTtl(Instant expiresAt, Instant now) {
        Duration configured = cacheProperties.getTtl();
        if (expiresAt == null) {
            return configured;
        }
        Duration remaining = Duration.between(now, expiresAt);
        return remaining.compareTo(configured) < 0 ? remaining : configured;
    }
}
