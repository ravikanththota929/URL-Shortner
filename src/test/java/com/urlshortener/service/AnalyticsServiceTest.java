package com.urlshortener.service;

import com.urlshortener.config.AnalyticsProperties;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.dto.AnalyticsResponse;
import com.urlshortener.exception.InvalidAnalyticsRangeException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.repository.ClickEventRepository;
import com.urlshortener.repository.ShortUrlRepository;
import com.urlshortener.repository.projection.DailyClickCount;
import com.urlshortener.repository.projection.ValueCount;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-08-04T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 8, 4);

    @Mock
    private ShortUrlRepository shortUrlRepository;

    @Mock
    private ClickEventRepository clickEventRepository;

    private AnalyticsService service;
    private UUID shortUrlId;

    @BeforeEach
    void setUp() {
        AnalyticsProperties properties = new AnalyticsProperties();
        properties.setDefaultRangeDays(30);
        properties.setMaxRangeDays(90);
        properties.setTopNLimit(10);

        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        service = new AnalyticsService(shortUrlRepository, clickEventRepository, properties, fixedClock,
                new SimpleMeterRegistry());

        shortUrlId = UUID.randomUUID();
        ShortUrl shortUrl = new ShortUrl(shortUrlId, "abc1234", "https://example.com", true, false, FIXED_NOW, null);
        lenient().when(shortUrlRepository.findByShortCode("abc1234")).thenReturn(Optional.of(shortUrl));
    }

    private void stubEmptyAggregations() {
        when(clickEventRepository.countByShortUrlIdAndOccurredAtBetween(eq(shortUrlId), any(), any()))
                .thenReturn(0L);
        when(clickEventRepository.countDistinctVisitorHashes(eq(shortUrlId), any(), any())).thenReturn(0L);
        when(clickEventRepository.countClicksByDay(eq(shortUrlId), any(), any())).thenReturn(List.of());
        when(clickEventRepository.topReferrers(eq(shortUrlId), any(), any(), eq(10))).thenReturn(List.of());
        when(clickEventRepository.topUserAgentFamilies(eq(shortUrlId), any(), any(), eq(10))).thenReturn(List.of());
    }

    @Test
    void noExplicitRange_defaultsToLast30Days() {
        stubEmptyAggregations();

        AnalyticsResponse response = service.getAnalytics("abc1234", null, null);

        assertThat(response.to()).isEqualTo(TODAY);
        assertThat(response.from()).isEqualTo(TODAY.minusDays(29));
    }

    @Test
    void explicitValidRange_isRespected() {
        stubEmptyAggregations();
        LocalDate from = LocalDate.of(2026, 7, 1);
        LocalDate to = LocalDate.of(2026, 7, 15);

        AnalyticsResponse response = service.getAnalytics("abc1234", from, to);

        assertThat(response.from()).isEqualTo(from);
        assertThat(response.to()).isEqualTo(to);
    }

    @Test
    void fromAfterTo_isRejected() {
        LocalDate from = LocalDate.of(2026, 7, 15);
        LocalDate to = LocalDate.of(2026, 7, 1);

        assertThatThrownBy(() -> service.getAnalytics("abc1234", from, to))
                .isInstanceOf(InvalidAnalyticsRangeException.class);
    }

    @Test
    void rangeExceedingMaximum_isRejected() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 6, 1); // well over 90 days

        assertThatThrownBy(() -> service.getAnalytics("abc1234", from, to))
                .isInstanceOf(InvalidAnalyticsRangeException.class);
    }

    @Test
    void rangeAtExactlyMaximum_isAccepted() {
        stubEmptyAggregations();
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = from.plusDays(89); // 90 days inclusive

        AnalyticsResponse response = service.getAnalytics("abc1234", from, to);

        assertThat(response.from()).isEqualTo(from);
        assertThat(response.to()).isEqualTo(to);
    }

    @Test
    void unknownShortCode_throws404Exception() {
        when(shortUrlRepository.findByShortCode("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getAnalytics("missing", null, null))
                .isInstanceOf(ShortUrlNotFoundException.class);
    }

    @Test
    void noClicks_returnsZeroValueResponse() {
        stubEmptyAggregations();

        AnalyticsResponse response = service.getAnalytics("abc1234", null, null);

        assertThat(response.totalClicks()).isZero();
        assertThat(response.uniqueVisitorsApprox()).isZero();
        assertThat(response.clicksByDay()).isEmpty();
        assertThat(response.topReferrers()).isEmpty();
        assertThat(response.topUserAgents()).isEmpty();
    }

    @Test
    void aggregationResults_areMappedToResponseDtos() {
        when(clickEventRepository.countByShortUrlIdAndOccurredAtBetween(eq(shortUrlId), any(), any()))
                .thenReturn(42L);
        when(clickEventRepository.countDistinctVisitorHashes(eq(shortUrlId), any(), any())).thenReturn(17L);

        DailyClickCount day1 = mock(DailyClickCount.class);
        when(day1.getDay()).thenReturn(LocalDate.of(2026, 8, 1));
        when(day1.getClickCount()).thenReturn(10L);
        when(clickEventRepository.countClicksByDay(eq(shortUrlId), any(), any())).thenReturn(List.of(day1));

        ValueCount referrer = mock(ValueCount.class);
        when(referrer.getValue()).thenReturn("https://google.com");
        when(referrer.getClickCount()).thenReturn(30L);
        when(clickEventRepository.topReferrers(eq(shortUrlId), any(), any(), eq(10))).thenReturn(List.of(referrer));

        ValueCount ua = mock(ValueCount.class);
        when(ua.getValue()).thenReturn("Chrome");
        when(ua.getClickCount()).thenReturn(25L);
        when(clickEventRepository.topUserAgentFamilies(eq(shortUrlId), any(), any(), eq(10))).thenReturn(List.of(ua));

        AnalyticsResponse response = service.getAnalytics("abc1234", null, null);

        assertThat(response.totalClicks()).isEqualTo(42L);
        assertThat(response.uniqueVisitorsApprox()).isEqualTo(17L);
        assertThat(response.clicksByDay()).hasSize(1);
        assertThat(response.clicksByDay().get(0).date()).isEqualTo(LocalDate.of(2026, 8, 1));
        assertThat(response.clicksByDay().get(0).count()).isEqualTo(10L);
        assertThat(response.topReferrers()).hasSize(1);
        assertThat(response.topReferrers().get(0).value()).isEqualTo("https://google.com");
        assertThat(response.topUserAgents()).hasSize(1);
        assertThat(response.topUserAgents().get(0).value()).isEqualTo("Chrome");
    }

    @Test
    void topLists_boundedToConfiguredLimit() {
        stubEmptyAggregations();

        service.getAnalytics("abc1234", null, null);

        // Verifies the service passes the configured top-N limit (10) through
        // to the repository rather than fetching unbounded rows.
        org.mockito.Mockito.verify(clickEventRepository)
                .topReferrers(eq(shortUrlId), any(), any(), eq(10));
        org.mockito.Mockito.verify(clickEventRepository)
                .topUserAgentFamilies(eq(shortUrlId), any(), any(), eq(10));
    }
}
