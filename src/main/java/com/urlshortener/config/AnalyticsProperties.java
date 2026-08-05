package com.urlshortener.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed, validated configuration for the analytics API and visitor
 * identification, replacing scattered magic values.
 */
@ConfigurationProperties(prefix = "app.analytics")
@Validated
public class AnalyticsProperties {

    @Min(1)
    private int defaultRangeDays = 30;

    @Min(1)
    private int maxRangeDays = 90;

    @Min(1)
    private int topNLimit = 10;

    /**
     * Base secret from which the actual daily-rotating visitor-hash salt is
     * derived (see {@code VisitorHashService}). The default below is a
     * clearly labeled, development-only value — it MUST be overridden via
     * the {@code APP_ANALYTICS_VISITOR_HASH_SALT} environment variable (or
     * equivalent secret management) in any real deployment.
     */
    @NotBlank
    private String visitorHashSalt = "dev-only-insecure-visitor-hash-salt-change-me";

    public int getDefaultRangeDays() {
        return defaultRangeDays;
    }

    public void setDefaultRangeDays(int defaultRangeDays) {
        this.defaultRangeDays = defaultRangeDays;
    }

    public int getMaxRangeDays() {
        return maxRangeDays;
    }

    public void setMaxRangeDays(int maxRangeDays) {
        this.maxRangeDays = maxRangeDays;
    }

    public int getTopNLimit() {
        return topNLimit;
    }

    public void setTopNLimit(int topNLimit) {
        this.topNLimit = topNLimit;
    }

    public String getVisitorHashSalt() {
        return visitorHashSalt;
    }

    public void setVisitorHashSalt(String visitorHashSalt) {
        this.visitorHashSalt = visitorHashSalt;
    }
}
