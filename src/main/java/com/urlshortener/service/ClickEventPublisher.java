package com.urlshortener.service;

/**
 * Hook invoked by {@code RedirectService} for every successfully resolved
 * redirect. {@link AsyncClickEventPublisher} is the (Feature 3) real
 * implementation — recording happens asynchronously and never adds latency
 * to the redirect response.
 */
public interface ClickEventPublisher {

    void publishClick(ClickEventContext context);
}
