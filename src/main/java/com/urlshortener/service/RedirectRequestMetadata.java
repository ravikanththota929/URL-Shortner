package com.urlshortener.service;

/**
 * Request-derived metadata passed from {@code RedirectController} into
 * {@code RedirectService}, so the service can hand it to
 * {@code ClickEventPublisher} without depending on the servlet API itself.
 */
public record RedirectRequestMetadata(String referrer, String userAgentFamily, String clientIp) {

    public static RedirectRequestMetadata empty() {
        return new RedirectRequestMetadata(null, null, null);
    }
}
