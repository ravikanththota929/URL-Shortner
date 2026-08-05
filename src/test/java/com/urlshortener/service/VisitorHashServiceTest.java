package com.urlshortener.service;

import com.urlshortener.config.AnalyticsProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class VisitorHashServiceTest {

    private static final Instant DAY_ONE = Instant.parse("2026-08-04T12:00:00Z");
    private static final Instant DAY_TWO = Instant.parse("2026-08-05T12:00:00Z");

    private AnalyticsProperties properties() {
        AnalyticsProperties properties = new AnalyticsProperties();
        properties.setVisitorHashSalt("test-salt");
        return properties;
    }

    private VisitorHashService serviceAt(Instant instant) {
        return new VisitorHashService(properties(), Clock.fixed(instant, ZoneOffset.UTC));
    }

    @Test
    void sameIpAndUserAgentOnSameDay_produceSameHash() {
        VisitorHashService service = serviceAt(DAY_ONE);

        String hash1 = service.hash("203.0.113.5", "Chrome");
        String hash2 = service.hash("203.0.113.5", "Chrome");

        assertThat(hash1).isEqualTo(hash2);
    }

    @Test
    void sameInputsOnDifferentDays_produceDifferentHashes() {
        String hashDayOne = serviceAt(DAY_ONE).hash("203.0.113.5", "Chrome");
        String hashDayTwo = serviceAt(DAY_TWO).hash("203.0.113.5", "Chrome");

        assertThat(hashDayOne).isNotEqualTo(hashDayTwo);
    }

    @Test
    void differentIp_producesDifferentHash() {
        VisitorHashService service = serviceAt(DAY_ONE);

        String hash1 = service.hash("203.0.113.5", "Chrome");
        String hash2 = service.hash("203.0.113.6", "Chrome");

        assertThat(hash1).isNotEqualTo(hash2);
    }

    @Test
    void differentUserAgent_producesDifferentHash() {
        VisitorHashService service = serviceAt(DAY_ONE);

        String hash1 = service.hash("203.0.113.5", "Chrome");
        String hash2 = service.hash("203.0.113.5", "Firefox");

        assertThat(hash1).isNotEqualTo(hash2);
    }

    @Test
    void hash_neverContainsRawIpAsSubstring() {
        VisitorHashService service = serviceAt(DAY_ONE);
        String clientIp = "203.0.113.5";

        String hash = service.hash(clientIp, "Chrome");

        assertThat(hash).doesNotContain(clientIp);
    }

    @Test
    void nullOrBlankInputs_handledSafelyWithoutThrowing() {
        VisitorHashService service = serviceAt(DAY_ONE);

        assertThat(service.hash(null, null)).isNotBlank();
        assertThat(service.hash(null, "")).isNotBlank();
        assertThat(service.hash("203.0.113.5", null)).isNotBlank();
    }

    @Test
    void hash_isHex64Characters() {
        VisitorHashService service = serviceAt(DAY_ONE);

        String hash = service.hash("203.0.113.5", "Chrome");

        assertThat(hash).hasSize(64);
        assertThat(hash).matches("[0-9a-f]{64}");
    }
}
