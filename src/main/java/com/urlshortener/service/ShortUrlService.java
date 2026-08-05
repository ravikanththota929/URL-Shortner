package com.urlshortener.service;

import com.urlshortener.cache.RedirectCacheException;
import com.urlshortener.cache.RedirectCacheService;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.dto.CreateShortUrlRequest;
import com.urlshortener.dto.CreateShortUrlResponse;
import com.urlshortener.dto.UrlMetadataResponse;
import com.urlshortener.exception.ShortCodeAlreadyExistsException;
import com.urlshortener.exception.ShortCodeGenerationException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class ShortUrlService {

    private static final Logger log = LoggerFactory.getLogger(ShortUrlService.class);
    private static final int MAX_GENERATION_ATTEMPTS = 5;

    private final ShortUrlRepository repository;
    private final ShortCodeGenerator shortCodeGenerator;
    private final Clock clock;
    private final RedirectCacheService redirectCacheService;
    private final String baseUrl;
    private final Counter createSuccessCounter;
    private final Counter createFailureCounter;

    public ShortUrlService(ShortUrlRepository repository,
                            ShortCodeGenerator shortCodeGenerator,
                            Clock clock,
                            RedirectCacheService redirectCacheService,
                            @Value("${app.base-url:http://localhost:8080}") String baseUrl,
                            MeterRegistry meterRegistry) {
        this.repository = repository;
        this.shortCodeGenerator = shortCodeGenerator;
        this.clock = clock;
        this.redirectCacheService = redirectCacheService;
        this.baseUrl = baseUrl;
        this.createSuccessCounter = Counter.builder("url.create.success").register(meterRegistry);
        this.createFailureCounter = Counter.builder("url.create.failure").register(meterRegistry);
    }

    @Transactional
    public CreateShortUrlResponse createShortUrl(CreateShortUrlRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }

        try {
            Instant now = clock.instant();
            boolean useCustomAlias = StringUtils.hasText(request.customAlias());

            ShortUrl saved = useCustomAlias
                    ? persistWithCustomAlias(request, now)
                    : persistWithGeneratedCode(request, now);

            // Invalidate any stale cache entry for this code — most importantly,
            // a prior negative-cache marker (e.g. from an earlier failed lookup)
            // must never shadow this newly created short code/alias.
            tryEvictCache(saved.getShortCode());

            createSuccessCounter.increment();
            return toCreateResponse(saved);
        } catch (RuntimeException e) {
            createFailureCounter.increment();
            throw e;
        }
    }


    @Transactional(readOnly = true)
    public UrlMetadataResponse getMetadata(String shortCode) {
        ShortUrl entity = repository.findByShortCode(shortCode)
                .orElseThrow(() -> new ShortUrlNotFoundException(shortCode));
        return toMetadataResponse(entity);
    }

    @Transactional
    public void deactivate(String shortCode) {
        ShortUrl entity = repository.findByShortCode(shortCode)
                .orElseThrow(() -> new ShortUrlNotFoundException(shortCode));

        if (entity.isActive()) {
            entity.deactivate(clock.instant());
            repository.save(entity);
            // Invalidate any cached redirect entry so it doesn't keep serving
            // a now-inactive URL until its TTL naturally expires.
            tryEvictCache(shortCode);
        }
        // Already inactive: idempotent no-op — repeated DELETE calls still succeed (204).
    }

    private void tryEvictCache(String shortCode) {
        try {
            redirectCacheService.evict(shortCode);
        } catch (RedirectCacheException e) {
            log.warn("Redis cache eviction failed [shortCode={}, reason={}]", shortCode, e.getMessage());
        }
    }

    private ShortUrl persistWithCustomAlias(CreateShortUrlRequest request, Instant now) {
        String alias = request.customAlias();

        if (repository.existsByShortCode(alias)) {
            throw new ShortCodeAlreadyExistsException(alias);
        }

        ShortUrl entity = new ShortUrl(
                UUID.randomUUID(), alias, request.longUrl(), true, true, now, request.expiresAt());
        try {
            return repository.save(entity);
        } catch (DataIntegrityViolationException e) {
            // Authoritative safety net for a concurrent create using the same
            // alias — closes the check-then-insert race the pre-check above
            // cannot fully prevent on its own.
            throw new ShortCodeAlreadyExistsException(alias, e);
        }
    }

    private ShortUrl persistWithGeneratedCode(CreateShortUrlRequest request, Instant now) {
        for (int attempt = 1; attempt <= MAX_GENERATION_ATTEMPTS; attempt++) {
            String candidate = shortCodeGenerator.generate();

            if (repository.existsByShortCode(candidate)) {
                continue;
            }

            ShortUrl entity = new ShortUrl(
                    UUID.randomUUID(), candidate, request.longUrl(), true, false, now, request.expiresAt());
            try {
                return repository.save(entity);
            } catch (DataIntegrityViolationException e) {
                // Lost a race between existsByShortCode() and save(); try another candidate.
            }
        }
        throw new ShortCodeGenerationException(MAX_GENERATION_ATTEMPTS);
    }

    private CreateShortUrlResponse toCreateResponse(ShortUrl entity) {
        return new CreateShortUrlResponse(
                entity.getShortCode(),
                baseUrl + "/r/" + entity.getShortCode(),
                entity.getLongUrl(),
                entity.getCreatedAt(),
                entity.getExpiresAt(),
                entity.isActive()
        );
    }

    private UrlMetadataResponse toMetadataResponse(ShortUrl entity) {
        return new UrlMetadataResponse(
                entity.getShortCode(),
                entity.getLongUrl(),
                entity.isActive(),
                entity.getCreatedAt(),
                entity.getExpiresAt(),
                entity.getDeactivatedAt()
        );
    }
}
