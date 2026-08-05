package com.urlshortener.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Infrastructure-independent: mocks Spring Data Redis's own client
 * abstraction ({@link StringRedisTemplate}) rather than a real Redis
 * instance — no Redis server is required to run these tests.
 */
@ExtendWith(MockitoExtension.class)
class RedisRedirectCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private RedisRedirectCacheService cacheService;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        cacheService = new RedisRedirectCacheService(redisTemplate, objectMapper);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void find_cacheMiss_returnsEmpty() {
        when(valueOperations.get("short-url:missing")).thenReturn(null);

        assertThat(cacheService.find("missing")).isEmpty();
    }

    @Test
    void find_positiveEntry_deserializesCorrectly() throws Exception {
        CachedRedirectEntry entry = CachedRedirectEntry.redirect("abc1234", "https://example.com", true, null);
        String json = objectMapper.writeValueAsString(entry);
        when(valueOperations.get("short-url:abc1234")).thenReturn(json);

        Optional<CachedRedirectEntry> result = cacheService.find("abc1234");

        assertThat(result).isPresent();
        assertThat(result.get().type()).isEqualTo(CachedRedirectEntry.EntryType.REDIRECT);
        assertThat(result.get().longUrl()).isEqualTo("https://example.com");
    }

    @Test
    void find_negativeEntry_deserializesAsNegative() throws Exception {
        CachedRedirectEntry entry = CachedRedirectEntry.negative("missing");
        String json = objectMapper.writeValueAsString(entry);
        when(valueOperations.get("short-url:missing")).thenReturn(json);

        Optional<CachedRedirectEntry> result = cacheService.find("missing");

        assertThat(result).isPresent();
        assertThat(result.get().type()).isEqualTo(CachedRedirectEntry.EntryType.NEGATIVE);
    }

    @Test
    void find_redisThrows_wrappedAsRedirectCacheException() {
        when(valueOperations.get(anyString())).thenThrow(new QueryTimeoutException("timeout"));

        assertThatThrownBy(() -> cacheService.find("abc1234"))
                .isInstanceOf(RedirectCacheException.class);
    }

    @Test
    void cacheRedirect_writesSerializedEntryWithTtl() {
        cacheService.cacheRedirect("abc1234", "https://example.com", true, null, Duration.ofMinutes(10));

        verify(valueOperations).set(eq("short-url:abc1234"), any(String.class), eq(Duration.ofMinutes(10)));
    }

    @Test
    void evict_deletesKey() {
        cacheService.evict("abc1234");

        verify(redisTemplate).delete("short-url:abc1234");
    }

    @Test
    void evict_redisThrows_wrappedAsRedirectCacheException() {
        when(redisTemplate.delete(anyString())).thenThrow(new QueryTimeoutException("timeout"));

        assertThatThrownBy(() -> cacheService.evict("abc1234"))
                .isInstanceOf(RedirectCacheException.class);
    }
}
