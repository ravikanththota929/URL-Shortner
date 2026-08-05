package com.urlshortener.ratelimit;

import com.urlshortener.config.RateLimitProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Infrastructure-independent: mocks {@link StringRedisTemplate} rather than
 * a real Redis instance — no Redis server is required to run these tests.
 * Real Redis INCR/EXPIRE atomicity is NOT validated here (see README).
 */
@ExtendWith(MockitoExtension.class)
class RedisRateLimitServiceTest {

    private static final String CLIENT_IP = "203.0.113.7";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private RateLimitProperties properties;
    private RedisRateLimitService service;

    @BeforeEach
    void setUp() {
        properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.setRequestsPerWindow(10);
        properties.setWindow(Duration.ofMinutes(1));
        service = new RedisRateLimitService(redisTemplate, properties, new SimpleMeterRegistry());
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void belowLimit_isAllowed() {
        when(valueOperations.increment(anyString())).thenReturn(5L);

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isTrue();
    }

    @Test
    void exactlyAtLimit_isAllowed() {
        when(valueOperations.increment(anyString())).thenReturn(10L);

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isTrue();
    }

    @Test
    void aboveLimit_isRejectedWithRetryAfter() {
        when(valueOperations.increment(anyString())).thenReturn(11L);
        when(redisTemplate.getExpire(anyString())).thenReturn(42L);

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.retryAfterSeconds()).isEqualTo(42L);
    }

    @Test
    void aboveLimit_noTtlAvailable_fallsBackToConfiguredWindow() {
        when(valueOperations.increment(anyString())).thenReturn(11L);
        when(redisTemplate.getExpire(anyString())).thenReturn(null);

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isFalse();
        assertThat(decision.retryAfterSeconds()).isEqualTo(60L);
    }

    @Test
    void differentClients_areIsolated() {
        when(valueOperations.increment(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return key.contains(hash(CLIENT_IP)) ? 11L : 1L;
        });

        RateLimitDecision first = service.checkAndRecord(CLIENT_IP);
        RateLimitDecision second = service.checkAndRecord("198.51.100.9");

        assertThat(first.allowed()).isFalse();
        assertThat(second.allowed()).isTrue();
    }

    @Test
    void redisFailure_failsOpen() {
        when(valueOperations.increment(anyString())).thenThrow(new QueryTimeoutException("redis down"));

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isTrue();
    }

    @Test
    void redisKey_neverContainsRawClientIp() {
        when(valueOperations.increment(anyString())).thenReturn(1L);

        service.checkAndRecord(CLIENT_IP);

        verify(valueOperations).increment(org.mockito.ArgumentMatchers.argThat(key -> !key.contains(CLIENT_IP)));
    }

    @Test
    void expiry_isAppliedOnlyWhenCounterIsFirstCreated() {
        when(valueOperations.increment(anyString())).thenReturn(1L);

        service.checkAndRecord(CLIENT_IP);

        verify(redisTemplate).expire(anyString(), eq(Duration.ofMinutes(1)));
    }

    @Test
    void expiry_isNotReappliedOnSubsequentIncrements() {
        when(valueOperations.increment(anyString())).thenReturn(2L);

        service.checkAndRecord(CLIENT_IP);

        verify(redisTemplate, never()).expire(anyString(), org.mockito.ArgumentMatchers.any(Duration.class));
    }

    @Test
    void disabled_alwaysAllowsWithoutTouchingRedis() {
        properties.setEnabled(false);

        RateLimitDecision decision = service.checkAndRecord(CLIENT_IP);

        assertThat(decision.allowed()).isTrue();
        verify(redisTemplate, never()).opsForValue();
    }

    private String hash(String clientIp) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(clientIp.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
