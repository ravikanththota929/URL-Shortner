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
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShortUrlServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-08-04T12:00:00Z");

    @Mock
    private ShortUrlRepository repository;

    @Mock
    private ShortCodeGenerator shortCodeGenerator;

    @Mock
    private RedirectCacheService redirectCacheService;

    private ShortUrlService service;
    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        meterRegistry = new SimpleMeterRegistry();
        service = new ShortUrlService(repository, shortCodeGenerator, fixedClock, redirectCacheService,
                "http://localhost:8080", meterRegistry);
    }

    @Test
    void createShortUrl_happyPath_generatesCodeAndPersists() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com/page", null, null);
        when(shortCodeGenerator.generate()).thenReturn("AbCdEfG");
        when(repository.existsByShortCode("AbCdEfG")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateShortUrlResponse response = service.createShortUrl(request);

        assertThat(response.shortCode()).isEqualTo("AbCdEfG");
        assertThat(response.shortUrl()).isEqualTo("http://localhost:8080/r/AbCdEfG");
        assertThat(response.longUrl()).isEqualTo("https://example.com/page");
        assertThat(response.createdAt()).isEqualTo(FIXED_NOW);
        assertThat(response.active()).isTrue();
        verify(repository).save(any(ShortUrl.class));
        assertThat(meterRegistry.get("url.create.success").counter().count()).isEqualTo(1.0);
    }

    @Test
    void createShortUrl_withCustomAlias_usesProvidedAlias() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "my-alias", null);
        when(repository.existsByShortCode("my-alias")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateShortUrlResponse response = service.createShortUrl(request);

        assertThat(response.shortCode()).isEqualTo("my-alias");
        verify(shortCodeGenerator, never()).generate();
    }

    @Test
    void createShortUrl_withDuplicateCustomAlias_throwsConflict() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "taken-alias", null);
        when(repository.existsByShortCode("taken-alias")).thenReturn(true);

        assertThatThrownBy(() -> service.createShortUrl(request))
                .isInstanceOf(ShortCodeAlreadyExistsException.class);

        verify(repository, never()).save(any());
        assertThat(meterRegistry.get("url.create.failure").counter().count()).isEqualTo(1.0);
    }

    @Test
    void createShortUrl_raceOnCustomAlias_throwsConflict() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "raced-alias", null);
        when(repository.existsByShortCode("raced-alias")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service.createShortUrl(request))
                .isInstanceOf(ShortCodeAlreadyExistsException.class);
    }

    @Test
    void createShortUrl_collisionOnGeneratedCode_retriesAndSucceeds() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", null, null);
        when(shortCodeGenerator.generate()).thenReturn("AAAAAAA", "BBBBBBB");
        when(repository.existsByShortCode("AAAAAAA")).thenReturn(true);
        when(repository.existsByShortCode("BBBBBBB")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateShortUrlResponse response = service.createShortUrl(request);

        assertThat(response.shortCode()).isEqualTo("BBBBBBB");
        verify(shortCodeGenerator, times(2)).generate();
        verify(repository, times(1)).save(any(ShortUrl.class));
    }

    @Test
    void createShortUrl_allAttemptsCollide_throwsGenerationException() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", null, null);
        when(shortCodeGenerator.generate()).thenReturn("AAAAAAA");
        when(repository.existsByShortCode("AAAAAAA")).thenReturn(true);

        assertThatThrownBy(() -> service.createShortUrl(request))
                .isInstanceOf(ShortCodeGenerationException.class);

        verify(repository, never()).save(any());
    }

    @Test
    void createShortUrl_nullRequest_throwsException() {
        assertThatThrownBy(() -> service.createShortUrl(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createShortUrl_withExpiration_persistsExpiryOnResponse() {
        Instant expiry = FIXED_NOW.plusSeconds(3600);
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", null, expiry);
        when(shortCodeGenerator.generate()).thenReturn("ExpCode1");
        when(repository.existsByShortCode("ExpCode1")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateShortUrlResponse response = service.createShortUrl(request);

        assertThat(response.expiresAt()).isEqualTo(expiry);
    }

    @Test
    void getMetadata_found_returnsResponse() {
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        UrlMetadataResponse response = service.getMetadata("abc1234");

        assertThat(response.shortCode()).isEqualTo("abc1234");
        assertThat(response.active()).isTrue();
    }

    @Test
    void getMetadata_notFound_throwsNotFoundException() {
        when(repository.findByShortCode("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMetadata("missing"))
                .isInstanceOf(ShortUrlNotFoundException.class);
    }

    @Test
    void deactivate_activeUrl_marksInactiveAndPersists() {
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        service.deactivate("abc1234");

        assertThat(entity.isActive()).isFalse();
        assertThat(entity.getDeactivatedAt()).isEqualTo(FIXED_NOW);
        verify(repository).save(entity);
        verify(redirectCacheService).evict("abc1234");
    }

    @Test
    void deactivate_alreadyInactive_isIdempotentNoOp() {
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        entity.deactivate(FIXED_NOW);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));

        service.deactivate("abc1234");

        verify(repository, never()).save(any());
        verify(redirectCacheService, never()).evict(any());
    }

    @Test
    void deactivate_notFound_throwsNotFoundException() {
        when(repository.findByShortCode("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deactivate("missing"))
                .isInstanceOf(ShortUrlNotFoundException.class);
    }

    @Test
    void createShortUrl_evictsAnyPriorNegativeCacheEntryForTheNewCode() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "my-alias", null);
        when(repository.existsByShortCode("my-alias")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.createShortUrl(request);

        verify(redirectCacheService).evict("my-alias");
    }

    @Test
    void createShortUrl_cacheEvictionFailure_doesNotFailCreation() {
        CreateShortUrlRequest request = new CreateShortUrlRequest("https://example.com", "my-alias", null);
        when(repository.existsByShortCode("my-alias")).thenReturn(false);
        when(repository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));
        org.mockito.Mockito.doThrow(new RedirectCacheException("boom", new RuntimeException()))
                .when(redirectCacheService).evict("my-alias");

        CreateShortUrlResponse response = service.createShortUrl(request);

        assertThat(response.shortCode()).isEqualTo("my-alias");
    }

    @Test
    void deactivate_cacheEvictionFailure_doesNotFailDeactivation() {
        ShortUrl entity = new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        when(repository.findByShortCode("abc1234")).thenReturn(Optional.of(entity));
        org.mockito.Mockito.doThrow(new RedirectCacheException("boom", new RuntimeException()))
                .when(redirectCacheService).evict("abc1234");

        service.deactivate("abc1234");

        assertThat(entity.isActive()).isFalse();
    }
}
