package com.urlshortener.controller;

import com.urlshortener.dto.CreateShortUrlRequest;
import com.urlshortener.dto.CreateShortUrlResponse;
import com.urlshortener.dto.UrlMetadataResponse;
import com.urlshortener.exception.RateLimitExceededException;
import com.urlshortener.ratelimit.RateLimitDecision;
import com.urlshortener.ratelimit.RateLimitService;
import com.urlshortener.service.ShortUrlService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/urls")
@Tag(name = "URL Management", description = "Create, inspect, and deactivate short URLs")
public class ShortUrlController {

    private final ShortUrlService shortUrlService;
    private final RateLimitService rateLimitService;

    public ShortUrlController(ShortUrlService shortUrlService, RateLimitService rateLimitService) {
        this.shortUrlService = shortUrlService;
        this.rateLimitService = rateLimitService;
    }

    @Operation(summary = "Create a short URL",
            description = "Creates a new short URL, optionally with a custom alias and/or an expiration time. "
                    + "Rate limited per client IP (see docs/architecture-decisions.md ADR-008); "
                    + "returns 429 with a Retry-After header when exceeded.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Short URL created",
                    content = @Content(schema = @Schema(implementation = CreateShortUrlResponse.class),
                            examples = @ExampleObject(value = "{"
                                    + "\"shortCode\":\"AbCdEfG\","
                                    + "\"shortUrl\":\"http://localhost:8080/r/AbCdEfG\","
                                    + "\"longUrl\":\"https://example.com/some/long/path\","
                                    + "\"createdAt\":\"2026-08-04T12:00:00Z\","
                                    + "\"expiresAt\":null,"
                                    + "\"active\":true}"))),
            @ApiResponse(responseCode = "400", description = "Invalid longUrl/customAlias/expiresAt",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Custom alias already in use",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Rate limit exceeded",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping
    public ResponseEntity<CreateShortUrlResponse> createShortUrl(@Valid @RequestBody CreateShortUrlRequest request,
                                                                   HttpServletRequest servletRequest) {
        RateLimitDecision decision = rateLimitService.checkAndRecord(servletRequest.getRemoteAddr());
        if (!decision.allowed()) {
            throw new RateLimitExceededException(decision.retryAfterSeconds());
        }

        CreateShortUrlResponse response = shortUrlService.createShortUrl(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Get short URL metadata",
            description = "Returns metadata for a short code, including whether it is active. "
                    + "No authentication/authorization is enforced in this MVP — see README security considerations.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Metadata found",
                    content = @Content(schema = @Schema(implementation = UrlMetadataResponse.class))),
            @ApiResponse(responseCode = "404", description = "Unknown short code",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/{shortCode}")
    public ResponseEntity<UrlMetadataResponse> getMetadata(
            @Parameter(description = "The short code (not the full URL)", example = "AbCdEfG")
            @PathVariable String shortCode) {
        return ResponseEntity.ok(shortUrlService.getMetadata(shortCode));
    }

    @Operation(summary = "Deactivate a short URL",
            description = "Idempotent: repeated calls on an already-deactivated code still return 204. "
                    + "No authentication/authorization is enforced in this MVP — see README security considerations.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Deactivated (or already inactive)", content = @Content),
            @ApiResponse(responseCode = "404", description = "Unknown short code (never existed)",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @DeleteMapping("/{shortCode}")
    public ResponseEntity<Void> deactivate(@PathVariable String shortCode) {
        shortUrlService.deactivate(shortCode);
        return ResponseEntity.noContent().build();
    }
}
