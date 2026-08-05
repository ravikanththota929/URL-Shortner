package com.urlshortener.controller;

import com.urlshortener.dto.CreateShortUrlResponse;
import com.urlshortener.dto.UrlMetadataResponse;
import com.urlshortener.exception.GlobalExceptionHandler;
import com.urlshortener.exception.ShortCodeAlreadyExistsException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.ratelimit.RateLimitDecision;
import com.urlshortener.ratelimit.RateLimitService;
import com.urlshortener.service.ShortUrlService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer slice test — mocks {@link ShortUrlService}/{@link RateLimitService},
 * so no PostgreSQL or Redis is required to run these tests. Bean Validation
 * (`@Valid` on {@code CreateShortUrlRequest}) runs for real, since it is
 * part of the MVC infrastructure loaded by {@code @WebMvcTest}.
 */
@WebMvcTest(controllers = ShortUrlController.class)
@Import(GlobalExceptionHandler.class)
class ShortUrlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ShortUrlService shortUrlService;

    @MockBean
    private RateLimitService rateLimitService;

    private void allowRateLimit() {
        when(rateLimitService.checkAndRecord(anyString())).thenReturn(RateLimitDecision.permit());
    }

    // ---- URL creation ----

    @Test
    void createShortUrl_validRequest_returns201WithGeneratedCode() throws Exception {
        allowRateLimit();
        CreateShortUrlResponse response = new CreateShortUrlResponse(
                "AbCdEfG", "http://localhost:8080/r/AbCdEfG", "https://example.com/page",
                Instant.parse("2026-08-04T12:00:00Z"), null, true);
        when(shortUrlService.createShortUrl(any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com/page\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("AbCdEfG"))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void createShortUrl_validRequestWithCustomAlias_returns201WithAlias() throws Exception {
        allowRateLimit();
        CreateShortUrlResponse response = new CreateShortUrlResponse(
                "my-alias", "http://localhost:8080/r/my-alias", "https://example.com",
                Instant.parse("2026-08-04T12:00:00Z"), null, true);
        when(shortUrlService.createShortUrl(any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com\",\"customAlias\":\"my-alias\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("my-alias"));
    }

    @Test
    void createShortUrl_invalidUrl_returns400WithErrorCode() throws Exception {
        allowRateLimit();

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"not-a-valid-url\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.instance").value("/api/v1/urls"));
    }

    @Test
    void createShortUrl_invalidCustomAlias_returns400() throws Exception {
        allowRateLimit();

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com\",\"customAlias\":\"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void createShortUrl_duplicateAlias_returns409() throws Exception {
        allowRateLimit();
        when(shortUrlService.createShortUrl(any())).thenThrow(new ShortCodeAlreadyExistsException("taken"));

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com\",\"customAlias\":\"taken\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("SHORT_CODE_ALREADY_EXISTS"));
    }

    @Test
    void createShortUrl_malformedJson_returns400() throws Exception {
        allowRateLimit();

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MALFORMED_REQUEST_BODY"));
    }

    @Test
    void createShortUrl_unsupportedContentType_returns415() throws Exception {
        allowRateLimit();

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("longUrl=https://example.com"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void createShortUrl_rateLimitExceeded_returns429WithRetryAfterHeader() throws Exception {
        when(rateLimitService.checkAndRecord(anyString())).thenReturn(RateLimitDecision.deny(30));

        mockMvc.perform(post("/api/v1/urls")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"longUrl\":\"https://example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }

    // ---- Metadata ----

    @Test
    void getMetadata_activeRecord_returns200() throws Exception {
        UrlMetadataResponse response = new UrlMetadataResponse(
                "abc1234", "https://example.com", true,
                Instant.parse("2026-08-04T12:00:00Z"), null, null);
        when(shortUrlService.getMetadata("abc1234")).thenReturn(response);

        mockMvc.perform(get("/api/v1/urls/abc1234"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void getMetadata_inactiveRecord_returns200WithActiveFalse() throws Exception {
        UrlMetadataResponse response = new UrlMetadataResponse(
                "abc1234", "https://example.com", false,
                Instant.parse("2026-08-04T12:00:00Z"), null, Instant.parse("2026-08-04T13:00:00Z"));
        when(shortUrlService.getMetadata("abc1234")).thenReturn(response);

        mockMvc.perform(get("/api/v1/urls/abc1234"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void getMetadata_unknownCode_returns404() throws Exception {
        when(shortUrlService.getMetadata("missing")).thenThrow(new ShortUrlNotFoundException("missing"));

        mockMvc.perform(get("/api/v1/urls/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHORT_URL_NOT_FOUND"));
    }

    // ---- Deactivate ----

    @Test
    void deactivate_firstCall_returns204() throws Exception {
        mockMvc.perform(delete("/api/v1/urls/abc1234"))
                .andExpect(status().isNoContent());
    }

    @Test
    void deactivate_repeatCall_stillReturns204() throws Exception {
        // Idempotent by contract — the mocked service simply completes
        // normally both times, mirroring the real service's no-op behavior
        // on an already-inactive code.
        mockMvc.perform(delete("/api/v1/urls/abc1234"))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/urls/abc1234"))
                .andExpect(status().isNoContent());
    }

    @Test
    void deactivate_neverExistingCode_returns404() throws Exception {
        org.mockito.Mockito.doThrow(new ShortUrlNotFoundException("missing"))
                .when(shortUrlService).deactivate("missing");

        mockMvc.perform(delete("/api/v1/urls/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHORT_URL_NOT_FOUND"));
    }
}
