package com.urlshortener.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed, validated configuration for per-IP creation-endpoint rate limiting
 * (see {@code RedisRateLimitService}). Scope is deliberately limited to
 * {@code POST /api/v1/urls} — see docs/architecture-decisions.md ADR-008.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
@Validated
public class RateLimitProperties {

    private boolean enabled = true;

    @Min(1)
    private int requestsPerWindow = 10;

    @NotNull
    private Duration window = Duration.ofMinutes(1);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getRequestsPerWindow() {
        return requestsPerWindow;
    }

    public void setRequestsPerWindow(int requestsPerWindow) {
        this.requestsPerWindow = requestsPerWindow;
    }

    public Duration getWindow() {
        return window;
    }

    public void setWindow(Duration window) {
        this.window = window;
    }
}
