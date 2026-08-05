package com.urlshortener.cache;

import java.time.Instant;

/**
 * The subset of short-URL data the redirect path actually needs, cached
 * independently of the JPA entity (the entity itself is never cached
 * directly). {@code type} distinguishes a genuine cached redirect record
 * from a short-lived negative-cache marker for an unknown short code, so a
 * negative marker can never be mistaken for — or shadow — a real record.
 */
public record CachedRedirectEntry(EntryType type, String shortCode, String longUrl, boolean active, Instant expiresAt) {

    public enum EntryType {
        REDIRECT,
        NEGATIVE
    }

    public static CachedRedirectEntry redirect(String shortCode, String longUrl, boolean active, Instant expiresAt) {
        return new CachedRedirectEntry(EntryType.REDIRECT, shortCode, longUrl, active, expiresAt);
    }

    public static CachedRedirectEntry negative(String shortCode) {
        return new CachedRedirectEntry(EntryType.NEGATIVE, shortCode, null, false, null);
    }
}
