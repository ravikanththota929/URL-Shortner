package com.urlshortener.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UserAgentNormalizerTest {

    private final UserAgentNormalizer normalizer = new UserAgentNormalizer();

    @Test
    void chromeUserAgent_normalizesToChrome() {
        String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/115.0.0.0 Safari/537.36";

        assertThat(normalizer.normalize(ua)).isEqualTo("Chrome");
    }

    @Test
    void firefoxUserAgent_normalizesToFirefox() {
        String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:109.0) Gecko/20100101 Firefox/115.0";

        assertThat(normalizer.normalize(ua)).isEqualTo("Firefox");
    }

    @Test
    void safariUserAgent_normalizesToSafari() {
        String ua = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
                + "(KHTML, like Gecko) Version/16.5 Safari/605.1.15";

        assertThat(normalizer.normalize(ua)).isEqualTo("Safari");
    }

    @Test
    void edgeUserAgent_normalizesToEdgeNotChrome() {
        String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/115.0.0.0 Safari/537.36 Edg/115.0.1901.183";

        assertThat(normalizer.normalize(ua)).isEqualTo("Edge");
    }

    @Test
    void unrecognizedUserAgent_normalizesToOther() {
        assertThat(normalizer.normalize("SomeCustomBot/1.0")).isEqualTo("Other");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void missingUserAgent_normalizesToUnknown(String ua) {
        assertThat(normalizer.normalize(ua)).isEqualTo("Unknown");
    }
}
