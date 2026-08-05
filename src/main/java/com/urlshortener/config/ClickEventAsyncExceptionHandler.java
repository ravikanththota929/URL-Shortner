package com.urlshortener.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;

import java.lang.reflect.Method;

/**
 * Without this, exceptions thrown from {@code void}-returning {@code @Async}
 * methods are silently swallowed by Spring. Logs a sanitized warning (no
 * stack trace, no method arguments that could contain click-event context)
 * and increments {@code analytics.persist.failure}.
 */
public class ClickEventAsyncExceptionHandler implements AsyncUncaughtExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ClickEventAsyncExceptionHandler.class);

    private final Counter persistFailureCounter;

    public ClickEventAsyncExceptionHandler(MeterRegistry meterRegistry) {
        this.persistFailureCounter = Counter.builder("analytics.persist.failure").register(meterRegistry);
    }

    @Override
    public void handleUncaughtException(Throwable ex, Method method, Object... params) {
        log.warn("Uncaught exception in async click-event task [method={}, exceptionType={}]",
                method.getName(), ex.getClass().getSimpleName());
        persistFailureCounter.increment();
    }
}
