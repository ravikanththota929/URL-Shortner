package com.urlshortener.service;

/**
 * Everything the async click-recording pipeline needs, captured
 * synchronously by the redirect controller before handing off. {@code
 * clientIp} is used only transiently (to compute the visitor hash) — it is
 * never persisted or logged.
 */
public record ClickEventContext(String shortCode, String referrer, String userAgentFamily, String clientIp) {
}
