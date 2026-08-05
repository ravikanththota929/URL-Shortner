package com.urlshortener.ratelimit;

/**
 * Per-IP rate limiting for {@code POST /api/v1/urls} only (see
 * docs/architecture-decisions.md ADR-008). Implementations must fail open —
 * a rate-limiter dependency failure must never block URL creation.
 */
public interface RateLimitService {

    RateLimitDecision checkAndRecord(String clientIp);
}
