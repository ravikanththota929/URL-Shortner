package com.urlshortener.cache;

/**
 * Signals that the Redis-backed cache could not be read from or written to
 * (connection failure, timeout, unreadable entry, etc.). Callers are
 * expected to catch this and fall back to PostgreSQL — Redis is never the
 * source of truth.
 */
public class RedirectCacheException extends RuntimeException {

    public RedirectCacheException(String message, Throwable cause) {
        super(message, cause);
    }
}
