package com.urlshortener.config;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * Dedicated bounded executor for click-event recording (see
 * {@code ClickEventRecordingTask}). Configured explicitly rather than
 * relying on Spring's default (unbounded) {@code SimpleAsyncTaskExecutor},
 * and with an explicit {@link AsyncUncaughtExceptionHandler} since
 * {@code @Async void} methods otherwise silently swallow exceptions.
 */
@Configuration
@EnableAsync
public class AsyncConfig implements AsyncConfigurer {

    private final AsyncExecutionProperties properties;
    private final MeterRegistry meterRegistry;

    public AsyncConfig(AsyncExecutionProperties properties, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.meterRegistry = meterRegistry;
    }

    @Bean(name = "clickEventExecutor")
    public ThreadPoolTaskExecutor clickEventExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getCorePoolSize());
        executor.setMaxPoolSize(properties.getMaxPoolSize());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setThreadNamePrefix("click-event-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds((int) properties.getShutdownWait().toSeconds());
        executor.setRejectedExecutionHandler(new LoggingRejectedExecutionHandler(meterRegistry));
        executor.initialize();
        return executor;
    }

    @Override
    public Executor getAsyncExecutor() {
        return clickEventExecutor();
    }

    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return new ClickEventAsyncExceptionHandler(meterRegistry);
    }
}
