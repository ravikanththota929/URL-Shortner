package com.urlshortener.service;

/**
 * Outcome of a redirect lookup, returned by {@code RedirectService} to
 * {@code RedirectController}. {@code longUrl} is only populated for
 * {@link Outcome#FOUND} — it is deliberately never included in an error
 * response body.
 */
public record RedirectResult(Outcome outcome, String longUrl) {

    public enum Outcome {
        FOUND,
        NOT_FOUND,
        EXPIRED
    }

    public static RedirectResult found(String longUrl) {
        return new RedirectResult(Outcome.FOUND, longUrl);
    }

    public static RedirectResult notFound() {
        return new RedirectResult(Outcome.NOT_FOUND, null);
    }

    public static RedirectResult expired() {
        return new RedirectResult(Outcome.EXPIRED, null);
    }
}
