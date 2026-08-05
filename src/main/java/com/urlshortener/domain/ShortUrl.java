package com.urlshortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Aggregate root for a shortened URL. No optimistic locking (no
 * {@code @Version}) — deliberately dropped per the architecture review
 * (docs/architecture-decisions.md) as unnecessary complexity for this
 * entity's actual mutation pattern (a single deactivate transition).
 */
@Entity
@Table(name = "short_urls")
public class ShortUrl {

    @Id
    private UUID id;

    @Column(name = "short_code", nullable = false, unique = true, length = 32)
    private String shortCode;

    @Column(name = "long_url", nullable = false, length = 2048)
    private String longUrl;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "custom_alias_used", nullable = false)
    private boolean customAliasUsed;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    protected ShortUrl() {
        // required by JPA
    }

    public ShortUrl(UUID id, String shortCode, String longUrl, boolean active,
                     boolean customAliasUsed, Instant createdAt, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.shortCode = Objects.requireNonNull(shortCode, "shortCode must not be null");
        this.longUrl = Objects.requireNonNull(longUrl, "longUrl must not be null");
        this.active = active;
        this.customAliasUsed = customAliasUsed;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.expiresAt = expiresAt;
    }

    /**
     * Marks this short URL inactive. Idempotent at the caller's discretion —
     * calling this again simply overwrites {@code deactivatedAt}; callers
     * that want strict idempotency should check {@link #isActive()} first
     * (see {@code ShortUrlService.deactivate}).
     */
    public void deactivate(Instant timestamp) {
        this.active = false;
        this.deactivatedAt = timestamp;
    }

    public UUID getId() {
        return id;
    }

    public String getShortCode() {
        return shortCode;
    }

    public String getLongUrl() {
        return longUrl;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isCustomAliasUsed() {
        return customAliasUsed;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ShortUrl other)) {
            return false;
        }
        return Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
