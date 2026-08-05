package com.urlshortener.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AsyncClickEventPublisherTest {

    @Mock
    private ClickEventRecordingTask recordingTask;

    private AsyncClickEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new AsyncClickEventPublisher(recordingTask, new SimpleMeterRegistry());
    }

    @Test
    void publishClick_delegatesToRecordingTask() {
        ClickEventContext context = new ClickEventContext("abc1234", "https://example.com", "Chrome", "203.0.113.5");

        publisher.publishClick(context);

        verify(recordingTask, times(1)).recordAsync(context);
    }

    @Test
    void publishClick_incrementsSubmittedCounter() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AsyncClickEventPublisher meteredPublisher = new AsyncClickEventPublisher(recordingTask, registry);
        ClickEventContext context = new ClickEventContext("abc1234", null, "Chrome", "203.0.113.5");

        meteredPublisher.publishClick(context);

        org.assertj.core.api.Assertions.assertThat(registry.get("analytics.event.submitted").counter().count())
                .isEqualTo(1.0);
    }
}
