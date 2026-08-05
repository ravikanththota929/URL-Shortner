package com.urlshortener.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only click event record — no updates after creation, so no setters
 * are provided beyond the constructor.
 */
@Entity
@Table(name = "click_events")
public class ClickEvent {

    @Id
    private UUID id;

    @Column(name = "short_url_id", nullable = false)
    private UUID shortUrlId;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "referrer", length = 512)
    private String referrer;

    @Column(name = "user_agent_family", length = 128)
    private String userAgentFamily;

    @Column(name = "visitor_hash", length = 64)
    private String visitorHash;

    protected ClickEvent() {
        // required by JPA
    }

    public ClickEvent(UUID id, UUID shortUrlId, Instant occurredAt, String referrer,
                       String userAgentFamily, String visitorHash) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.shortUrlId = Objects.requireNonNull(shortUrlId, "shortUrlId must not be null");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        this.referrer = referrer;
        this.userAgentFamily = userAgentFamily;
        this.visitorHash = visitorHash;
    }

    public UUID getId() {
        return id;
    }

    public UUID getShortUrlId() {
        return shortUrlId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public String getReferrer() {
        return referrer;
    }

    public String getUserAgentFamily() {
        return userAgentFamily;
    }

    public String getVisitorHash() {
        return visitorHash;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ClickEvent other)) {
            return false;
        }
        return Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
