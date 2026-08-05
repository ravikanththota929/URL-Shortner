package com.urlshortener.repository.projection;

/**
 * Generic "value + count" projection used for top-referrer and top-user-agent
 * aggregations (see {@code ClickEventRepository}).
 */
public interface ValueCount {

    String getValue();

    long getClickCount();
}
