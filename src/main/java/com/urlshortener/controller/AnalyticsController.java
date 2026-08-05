package com.urlshortener.controller;

import com.urlshortener.dto.AnalyticsResponse;
import com.urlshortener.service.AnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/urls")
@Tag(name = "Analytics", description = "Read-only click-analytics aggregation for a short URL")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @Operation(summary = "Get click analytics for a short URL",
            description = "`from`/`to` are optional ISO-8601 dates. If omitted, `to` defaults to today (UTC) and "
                    + "`from` defaults to `app.analytics.default-range-days` (30) days before `to`. The requested "
                    + "range (inclusive) must not exceed `app.analytics.max-range-days` (90 days) and `from` must "
                    + "not be after `to` — both violations return 400. Analytics remain available for inactive/"
                    + "expired short codes; only an unknown short code returns 404. No authentication/authorization "
                    + "is enforced in this MVP — see README security considerations.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Analytics for the requested (or default) date range",
                    content = @Content(schema = @Schema(implementation = AnalyticsResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid date range (from after to, or range too large)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Unknown short code",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/{shortCode}/analytics")
    public AnalyticsResponse getAnalytics(
            @Parameter(description = "The short code (not the full URL)", example = "AbCdEfG")
            @PathVariable String shortCode,
            @Parameter(description = "Start of the date range (inclusive), defaults to 30 days before `to`")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "End of the date range (inclusive), defaults to today (UTC)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return analyticsService.getAnalytics(shortCode, from, to);
    }
}
