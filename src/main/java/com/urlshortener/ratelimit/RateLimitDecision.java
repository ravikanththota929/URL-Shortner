package com.urlshortener.ratelimit;

/**
 * Outcome of a rate-limit check. {@code retryAfterSeconds} is only
 * meaningful when {@code allowed} is {@code false} and is used to populate
 * the {@code Retry-After} response header.
 */
public record RateLimitDecision(boolean allowed, long retryAfterSeconds) {

    public static RateLimitDecision permit() {
        return new RateLimitDecision(true, 0);
    }

    public static RateLimitDecision deny(long retryAfterSeconds) {
        return new RateLimitDecision(false, retryAfterSeconds);
    }
}
