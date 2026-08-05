package com.urlshortener.controller;

import com.urlshortener.dto.AnalyticsResponse;
import com.urlshortener.exception.GlobalExceptionHandler;
import com.urlshortener.exception.InvalidAnalyticsRangeException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.service.AnalyticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer slice test — mocks {@link AnalyticsService}, so no PostgreSQL is
 * required to run these tests.
 */
@WebMvcTest(controllers = AnalyticsController.class)
@Import(GlobalExceptionHandler.class)
class AnalyticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AnalyticsService analyticsService;

    @Test
    void validRequest_returns200WithAnalyticsBody() throws Exception {
        AnalyticsResponse response = new AnalyticsResponse(
                "abc1234", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31),
                42L, 17L, List.of(), List.of(), List.of());
        when(analyticsService.getAnalytics(eq("abc1234"), any(), any())).thenReturn(response);

        mockMvc.perform(get("/api/v1/urls/abc1234/analytics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value("abc1234"))
                .andExpect(jsonPath("$.totalClicks").value(42))
                .andExpect(jsonPath("$.uniqueVisitorsApprox").value(17));
    }

    @Test
    void explicitDateRange_isPassedThroughToService() throws Exception {
        AnalyticsResponse response = new AnalyticsResponse(
                "abc1234", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 15),
                0L, 0L, List.of(), List.of(), List.of());
        when(analyticsService.getAnalytics("abc1234", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 15)))
                .thenReturn(response);

        mockMvc.perform(get("/api/v1/urls/abc1234/analytics?from=2026-07-01&to=2026-07-15"))
                .andExpect(status().isOk());
    }

    @Test
    void invalidRange_returns400ProblemDetail() throws Exception {
        when(analyticsService.getAnalytics(eq("abc1234"), any(), any()))
                .thenThrow(new InvalidAnalyticsRangeException("'from' must not be after 'to'"));

        mockMvc.perform(get("/api/v1/urls/abc1234/analytics?from=2026-07-15&to=2026-07-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownShortCode_returns404ProblemDetail() throws Exception {
        when(analyticsService.getAnalytics(eq("missing"), any(), any()))
                .thenThrow(new ShortUrlNotFoundException("missing"));

        mockMvc.perform(get("/api/v1/urls/missing/analytics"))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedDateParameter_returns400WithStableErrorCode() throws Exception {
        mockMvc.perform(get("/api/v1/urls/abc1234/analytics?from=not-a-date"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_PARAMETER"));
    }

    @Test
    void invalidRange_errorResponse_hasStableErrorCodeAndNoInternalDetails() throws Exception {
        when(analyticsService.getAnalytics(eq("abc1234"), any(), any()))
                .thenThrow(new InvalidAnalyticsRangeException("'from' must not be after 'to'"));

        mockMvc.perform(get("/api/v1/urls/abc1234/analytics?from=2026-07-15&to=2026-07-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ANALYTICS_RANGE"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.detail").value("'from' must not be after 'to'"));
    }
}

