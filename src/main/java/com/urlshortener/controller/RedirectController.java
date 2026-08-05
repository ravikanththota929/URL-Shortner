package com.urlshortener.controller;

import com.urlshortener.exception.ShortUrlExpiredException;
import com.urlshortener.exception.ShortUrlNotFoundException;
import com.urlshortener.service.RedirectRequestMetadata;
import com.urlshortener.service.RedirectResult;
import com.urlshortener.service.RedirectService;
import com.urlshortener.service.UserAgentNormalizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Public redirect endpoint. Deliberately separate from
 * {@code /api/v1/urls} (see {@code ShortUrlController}) so the redirect
 * path can be reasoned about/scaled independently. Never returns the target
 * URL in a JSON body — only via the {@code Location} header on a 302.
 *
 * <p>Collects request metadata (IP, User-Agent, Referer) for click
 * recording. Per the approved proxy-trust posture, {@code
 * HttpServletRequest.getRemoteAddr()} is used rather than trusting
 * {@code X-Forwarded-For}, since no proxy configuration has been approved
 * for this prototype.
 */
@RestController
@Tag(name = "Redirect", description = "Public short-code redirect endpoint")
public class RedirectController {

    private static final int MAX_REFERRER_LENGTH = 512;

    private final RedirectService redirectService;
    private final UserAgentNormalizer userAgentNormalizer;

    public RedirectController(RedirectService redirectService, UserAgentNormalizer userAgentNormalizer) {
        this.redirectService = redirectService;
        this.userAgentNormalizer = userAgentNormalizer;
    }

    @Operation(summary = "Redirect to the original URL",
            description = "On success, responds 302 Found with the Location header set to the original long URL. "
                    + "The target URL is never returned in a JSON body. An unknown or deactivated short code both "
                    + "return 404 (so a disabled link's prior existence is not revealed); an expired short code "
                    + "returns 410 Gone. Note: this service never fetches the target URL itself — it only issues "
                    + "a redirect for the client's own browser to follow, so classic server-side SSRF does not "
                    + "apply (see docs/architecture-decisions.md ADR-007). Destination reputation/phishing "
                    + "checking is out of scope for this MVP.")
    @ApiResponses({
            @ApiResponse(responseCode = "302", description = "Redirect to the original URL (see Location header)",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Unknown or inactive short code",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "410", description = "Short code has expired",
                    content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/r/{shortCode}")
    public ResponseEntity<Void> redirect(
            @Parameter(description = "The short code (not the full URL)", example = "AbCdEfG")
            @PathVariable String shortCode,
            HttpServletRequest request) {
        RedirectRequestMetadata metadata = extractMetadata(request);
        RedirectResult result = redirectService.getRedirect(shortCode, metadata);

        return switch (result.outcome()) {
            case FOUND -> ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(result.longUrl()))
                    .build();
            case NOT_FOUND -> throw new ShortUrlNotFoundException(shortCode);
            case EXPIRED -> throw new ShortUrlExpiredException(shortCode);
        };
    }

    private RedirectRequestMetadata extractMetadata(HttpServletRequest request) {
        String referrer = trimReferrer(request.getHeader("Referer"));
        String userAgentFamily = userAgentNormalizer.normalize(request.getHeader("User-Agent"));
        String clientIp = request.getRemoteAddr();
        return new RedirectRequestMetadata(referrer, userAgentFamily, clientIp);
    }

    private String trimReferrer(String referrer) {
        if (referrer == null) {
            return null;
        }
        String trimmed = referrer.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_REFERRER_LENGTH ? trimmed.substring(0, MAX_REFERRER_LENGTH) : trimmed;
    }
}
