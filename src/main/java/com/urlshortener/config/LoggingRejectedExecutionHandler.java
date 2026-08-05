package com.urlshortener.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Handles click-event tasks rejected because the bounded executor's queue is
 * full. Deliberately does not throw back to the caller (unlike the default
 * {@code AbortPolicy}) — a full analytics queue must never affect the
 * redirect response. Logs a sanitized warning and increments
 * {@code analytics.executor.rejected}, then drops the task.
 */
public class LoggingRejectedExecutionHandler implements RejectedExecutionHandler {

    private static final Logger log = LoggerFactory.getLogger(LoggingRejectedExecutionHandler.class);

    private final Counter rejectedCounter;

    public LoggingRejectedExecutionHandler(MeterRegistry meterRegistry) {
        this.rejectedCounter = Counter.builder("analytics.executor.rejected").register(meterRegistry);
    }

    @Override
    public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
        log.warn("Click-event task rejected — executor queue is full; dropping event");
        rejectedCounter.increment();
    }
}
