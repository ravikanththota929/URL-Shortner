package com.urlshortener.service;

import com.urlshortener.cache.CachedRedirectEntry;
import com.urlshortener.cache.RedirectCacheException;
import com.urlshortener.cache.RedirectCacheService;
import com.urlshortener.config.RedirectCacheProperties;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedirectServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-08-04T12:00:00Z");
    private static final RedirectRequestMetadata EMPTY_METADATA = RedirectRequestMetadata.empty();

    @Mock
    private RedirectCacheService cacheService;

    @Mock
    private ShortUrlRepository repository;

    @Mock
    private ClickEventPublisher clickEventPublisher;

    private RedirectService service;

    @BeforeEach
    void setUp() {
        RedirectCacheProperties cacheProperties = new RedirectCacheProperties();
        cacheProperties.setTtl(Duration.ofMinutes(10));
        cacheProperties.setNegativeTtl(Duration.ofSeconds(30));
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        service = new RedirectService(cacheService, repository, fixedClock, clickEventPublisher,
                cacheProperties, new SimpleMeterRegistry());
    }

    @Test
    void cacheHit_activeNonExpired_returnsFound() {
        when(cacheService.find("abc1234")).thenReturn(Optional.of(
                CachedRedirectEntry.redirect("abc1234", "https://example.com", true, null)));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.FOUND);
        assertThat(result.longUrl()).isEqualTo("https://example.com");
        verify(repository, never()).findByShortCode(any());
        verify(clickEventPublisher, times(1)).publishClick(any(ClickEventContext.class));
    }

    @Test
    void cacheMiss_thenRepositoryLookup_returnsFound() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.FOUND);
        verify(repository).findByShortCode("abc1234");
    }

    @Test
    void cacheMiss_repositoryHit_populatesCache() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        service.getRedirect("abc1234", EMPTY_METADATA);

        verify(cacheService).cacheRedirect(eq("abc1234"), eq("https://example.com"), eq(true),
                eq((Instant) null), eq(Duration.ofMinutes(10)));
    }

    @Test
    void unknownShortCode_returnsNotFoundAndWritesNegativeCache() {
        when(cacheService.find("missing")).thenReturn(Optional.empty());
        when(repository.findByShortCode("missing")).thenReturn(Optional.empty());

        RedirectResult result = service.getRedirect("missing", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.NOT_FOUND);
        verify(cacheService).cacheNegative("missing", Duration.ofSeconds(30));
        verify(clickEventPublisher, never()).publishClick(any());
    }

    @Test
    void inactiveUrl_returnsNotFoundAndPublishesNoClick() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        entity.deactivate(FIXED_NOW);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.NOT_FOUND);
        verify(clickEventPublisher, never()).publishClick(any());
    }

    @Test
    void expiredUrl_returnsExpiredAndPublishesNoClick() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        Instant pastExpiry = FIXED_NOW.minusSeconds(60);
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false,
                FIXED_NOW.minusSeconds(3600), pastExpiry);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.EXPIRED);
        verify(clickEventPublisher, never()).publishClick(any());
    }

    @Test
    void expirationBoundary_expiresAtExactlyNow_isExpired() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false,
                FIXED_NOW.minusSeconds(3600), FIXED_NOW);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.EXPIRED);
    }

    @Test
    void expirationBoundary_expiresOneSecondInFuture_isFound() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false,
                FIXED_NOW.minusSeconds(3600), FIXED_NOW.plusSeconds(1));
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.FOUND);
    }

    @Test
    void redisFailureOnRead_fallsBackToRepository() {
        when(cacheService.find("abc1234")).thenThrow(new RedirectCacheException("boom", new RuntimeException()));
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        RedirectResult result = service.getRedirect("abc1234", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.FOUND);
        verify(repository).findByShortCode("abc1234");
    }

    @Test
    void repositoryFailure_isNotHiddenAsNotFound() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        when(repository.findByShortCode("abc1234")).thenThrow(new QueryTimeoutException("db down"));

        assertThatThrownBy(() -> service.getRedirect("abc1234", EMPTY_METADATA))
                .isInstanceOf(QueryTimeoutException.class);
    }

    @Test
    void negativeCacheHit_returnsNotFoundWithoutQueryingRepository() {
        when(cacheService.find("missing")).thenReturn(Optional.of(CachedRedirectEntry.negative("missing")));

        RedirectResult result = service.getRedirect("missing", EMPTY_METADATA);

        assertThat(result.outcome()).isEqualTo(RedirectResult.Outcome.NOT_FOUND);
        verify(repository, never()).findByShortCode(any());
    }

    @Test
    void cacheTtl_boundedByUrlExpiration_whenExpirySoonerThanConfiguredTtl() {
        when(cacheService.find("abc1234")).thenReturn(Optional.empty());
        Instant soonExpiry = FIXED_NOW.plusSeconds(60); // sooner than the configured 10-minute TTL
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, soonExpiry);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        service.getRedirect("abc1234", EMPTY_METADATA);

        verify(cacheService).cacheRedirect(eq("abc1234"), eq("https://example.com"), eq(true),
                eq(soonExpiry), eq(Duration.ofSeconds(60)));
    }

    @Test
    void successfulRedirect_publishesExactlyOneClickWithRequestMetadata() {
        RedirectRequestMetadata metadata = new RedirectRequestMetadata("https://example.com", "Chrome", "203.0.113.5");
        when(cacheService.find("abc1234")).thenReturn(Optional.of(
                CachedRedirectEntry.redirect("abc1234", "https://example.com/target", true, null)));

        service.getRedirect("abc1234", metadata);

        verify(clickEventPublisher, times(1))
                .publishClick(new ClickEventContext("abc1234", "https://example.com", "Chrome", "203.0.113.5"));
    }
}
