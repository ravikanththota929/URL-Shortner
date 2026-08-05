package com.urlshortener.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

/**
 * Synchronous entry point called by {@code RedirectService}. Immediately
 * increments {@code analytics.event.submitted} and hands off to
 * {@link ClickEventRecordingTask#recordAsync}, which runs on the dedicated
 * bounded executor — this method itself returns essentially immediately, so
 * it does not add meaningful latency to the redirect response.
 */
@Service
public class AsyncClickEventPublisher implements ClickEventPublisher {

    private final ClickEventRecordingTask recordingTask;
    private final Counter submittedCounter;

    public AsyncClickEventPublisher(ClickEventRecordingTask recordingTask, MeterRegistry meterRegistry) {
        this.recordingTask = recordingTask;
        this.submittedCounter = Counter.builder("analytics.event.submitted").register(meterRegistry);
    }

    @Override
    public void publishClick(ClickEventContext context) {
        submittedCounter.increment();
        recordingTask.recordAsync(context);
    }
}
