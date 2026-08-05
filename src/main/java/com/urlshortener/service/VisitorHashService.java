package com.urlshortener.service;

import com.urlshortener.config.AnalyticsProperties;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Privacy-safe visitor identification: SHA-256(client IP + normalized
 * user-agent family + a daily-rotating server-side salt). The raw IP is
 * used only transiently, in memory, to compute the hash — it is never
 * persisted or logged (see docs/architecture-decisions.md ADR-006).
 *
 * <p>The configured {@code app.analytics.visitor-hash-salt} is a stable base
 * secret; the actual per-day salt used in the hash is derived from it plus
 * the current UTC date, so the derived salt itself genuinely rotates daily
 * — the same inputs on the same day always hash identically, but the same
 * inputs on a different day hash differently.
 */
@Service
public class VisitorHashService {

    private final String baseSalt;
    private final Clock clock;

    public VisitorHashService(AnalyticsProperties analyticsProperties, Clock clock) {
        this.baseSalt = analyticsProperties.getVisitorHashSalt();
        this.clock = clock;
    }

    public String hash(String clientIp, String userAgentFamily) {
        String ip = clientIp == null ? "" : clientIp;
        String ua = (userAgentFamily == null || userAgentFamily.isBlank()) ? "Unknown" : userAgentFamily;
        String dailySalt = deriveDailySalt();
        return sha256Hex(ip + '|' + ua + '|' + dailySalt);
    }

    private String deriveDailySalt() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        return sha256Hex(baseSalt + '|' + today);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hashBytes.length * 2);
            for (byte b : hashBytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is a mandatory JDK algorithm; this should never happen.
            throw new IllegalStateException("SHA-256 MessageDigest not available", e);
        }
    }
}
