package com.urlshortener.config;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

class LoggingRejectedExecutionHandlerTest {

    @Test
    void rejectedExecution_doesNotThrow() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        LoggingRejectedExecutionHandler handler = new LoggingRejectedExecutionHandler(registry);
        ThreadPoolExecutor executor = mock(ThreadPoolExecutor.class);

        assertThatCode(() -> handler.rejectedExecution(() -> { }, executor)).doesNotThrowAnyException();
    }

    @Test
    void rejectedExecution_incrementsRejectedCounter() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        LoggingRejectedExecutionHandler handler = new LoggingRejectedExecutionHandler(registry);
        ThreadPoolExecutor executor = mock(ThreadPoolExecutor.class);

        handler.rejectedExecution(() -> { }, executor);
        handler.rejectedExecution(() -> { }, executor);

        assertThat(registry.get("analytics.executor.rejected").counter().count()).isEqualTo(2.0);
    }
}
