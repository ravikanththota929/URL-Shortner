package com.urlshortener.dto;

import java.time.LocalDate;
import java.util.List;

public record AnalyticsResponse(
        String shortCode,
        LocalDate from,
        LocalDate to,
        long totalClicks,
        long uniqueVisitorsApprox,
        List<DailyCountEntry> clicksByDay,
        List<NamedCountEntry> topReferrers,
        List<NamedCountEntry> topUserAgents
) {
}
