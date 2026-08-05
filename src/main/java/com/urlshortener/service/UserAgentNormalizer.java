package com.urlshortener.service;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Lightweight user-agent family normalization — deliberately not a full
 * user-agent parsing library (no dependency justified for this level of
 * detail). Only a coarse family name is ever persisted; the raw
 * user-agent string is never stored (see docs/architecture-decisions.md
 * ADR-005).
 */
@Component
public class UserAgentNormalizer {

    public String normalize(String rawUserAgent) {
        if (rawUserAgent == null || rawUserAgent.isBlank()) {
            return "Unknown";
        }

        String ua = rawUserAgent.toLowerCase(Locale.ROOT);

        // Order matters: Edge and Chrome UA strings both also contain
        // "safari", and Edge also contains "chrome" — check the most
        // specific/distinguishing token first.
        if (ua.contains("edg/") || ua.contains("edge/")) {
            return "Edge";
        }
        if (ua.contains("chrome/") || ua.contains("chromium/")) {
            return "Chrome";
        }
        if (ua.contains("firefox/")) {
            return "Firefox";
        }
        if (ua.contains("safari/") && !ua.contains("chrome")) {
            return "Safari";
        }
        return "Other";
    }
}
