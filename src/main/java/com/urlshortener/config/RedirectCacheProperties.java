package com.urlshortener.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed, validated configuration for the redirect cache-aside behavior
 * (see {@code RedirectService}), replacing scattered magic TTL values.
 */
@ConfigurationProperties(prefix = "app.redirect-cache")
@Validated
public class RedirectCacheProperties {

    @NotNull
    private Duration ttl = Duration.ofMinutes(10);

    @NotNull
    private Duration negativeTtl = Duration.ofSeconds(30);

    public Duration getTtl() {
        return ttl;
    }

    public void setTtl(Duration ttl) {
        this.ttl = ttl;
    }

    public Duration getNegativeTtl() {
        return negativeTtl;
    }

    public void setNegativeTtl(Duration negativeTtl) {
        this.negativeTtl = negativeTtl;
    }
}
