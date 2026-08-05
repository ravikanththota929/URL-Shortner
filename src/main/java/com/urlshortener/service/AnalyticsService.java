package com.urlshortener.service;

import com.urlshortener.config.AnalyticsProperties;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.dto.AnalyticsResponse;
import com.urlshortener.dto.DailyCountEntry;
import com.urlshortener.dto.NamedCountEntry;
import com.urlshortener.exception.InvalidAnalyticsRangeException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.repository.ClickEventRepository;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Analytics remain readable for inactive/expired short URLs — this service
 * deliberately does not check {@code ShortUrl.active}/{@code expiresAt}; a
 * short code either exists (analytics available) or doesn't (404).
 */
@Service
public class AnalyticsService {

    private final ShortUrlRepository shortUrlRepository;
    private final ClickEventRepository clickEventRepository;
    private final AnalyticsProperties properties;
    private final Clock clock;
    private final Timer queryTimer;

    public AnalyticsService(ShortUrlRepository shortUrlRepository,
                             ClickEventRepository clickEventRepository,
                             AnalyticsProperties properties,
                             Clock clock,
                             io.micrometer.core.instrument.MeterRegistry meterRegistry) {
        this.shortUrlRepository = shortUrlRepository;
        this.clickEventRepository = clickEventRepository;
        this.properties = properties;
        this.clock = clock;
        this.queryTimer = Timer.builder("analytics.query.duration").register(meterRegistry);
    }

    public AnalyticsResponse getAnalytics(String shortCode, LocalDate fromParam, LocalDate toParam) {
        return queryTimer.record(() -> resolveAnalytics(shortCode, fromParam, toParam));
    }

    private AnalyticsResponse resolveAnalytics(String shortCode, LocalDate fromParam, LocalDate toParam) {
        ShortUrl shortUrl = shortUrlRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new ShortUrlNotFoundException(shortCode));

        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate to = toParam != null ? toParam : today;
        LocalDate from = fromParam != null ? fromParam : to.minusDays(properties.getDefaultRangeDays() - 1L);

        if (from.isAfter(to)) {
            throw new InvalidAnalyticsRangeException("'from' must not be after 'to'");
        }
        long rangeDaysInclusive = ChronoUnit.DAYS.between(from, to) + 1;
        if (rangeDaysInclusive > properties.getMaxRangeDays()) {
            throw new InvalidAnalyticsRangeException(
                    "date range must not exceed " + properties.getMaxRangeDays() + " days");
        }

        Instant fromInstant = from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toInstantExclusive = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        UUID shortUrlId = shortUrl.getId();
        int topN = properties.getTopNLimit();

        long totalClicks = clickEventRepository.countByShortUrlIdAndOccurredAtBetween(
                shortUrlId, fromInstant, toInstantExclusive);
        long uniqueVisitors = clickEventRepository.countDistinctVisitorHashes(
                shortUrlId, fromInstant, toInstantExclusive);

        List<DailyCountEntry> clicksByDay = clickEventRepository
                .countClicksByDay(shortUrlId, fromInstant, toInstantExclusive)
                .stream()
                .map(row -> new DailyCountEntry(row.getDay(), row.getClickCount()))
                .toList();

        List<NamedCountEntry> topReferrers = clickEventRepository
                .topReferrers(shortUrlId, fromInstant, toInstantExclusive, topN)
                .stream()
                .map(row -> new NamedCountEntry(row.getValue(), row.getClickCount()))
                .toList();

        List<NamedCountEntry> topUserAgents = clickEventRepository
                .topUserAgentFamilies(shortUrlId, fromInstant, toInstantExclusive, topN)
                .stream()
                .map(row -> new NamedCountEntry(row.getValue(), row.getClickCount()))
                .toList();

        return new AnalyticsResponse(shortCode, from, to, totalClicks, uniqueVisitors,
                clicksByDay, topReferrers, topUserAgents);
    }
}
