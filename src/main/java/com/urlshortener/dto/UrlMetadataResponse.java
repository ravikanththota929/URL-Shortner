package com.urlshortener.dto;

import java.time.Instant;

public record UrlMetadataResponse(
        String shortCode,
        String longUrl,
        boolean active,
        Instant createdAt,
        Instant expiresAt,
        Instant deactivatedAt
) {
}
