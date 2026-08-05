package com.urlshortener.dto;

import com.urlshortener.validation.ValidCustomAlias;
import com.urlshortener.validation.ValidUrl;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateShortUrlRequest(

        @NotBlank(message = "longUrl must not be blank")
        @Size(max = 2048, message = "longUrl must not exceed 2048 characters")
        @ValidUrl
        String longUrl,

        @ValidCustomAlias
        String customAlias,

        @Future(message = "expiresAt must be in the future")
        Instant expiresAt
) {
}
