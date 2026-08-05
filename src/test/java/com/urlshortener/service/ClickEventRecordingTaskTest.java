package com.urlshortener.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.urlshortener.domain.ClickEvent;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.repository.ClickEventRepository;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClickEventRecordingTaskTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-08-04T12:00:00Z");
    private static final String CLIENT_IP = "203.0.113.42";

    @Mock
    private ClickEventRepository clickEventRepository;

    @Mock
    private ShortUrlRepository shortUrlRepository;

    @Mock
    private VisitorHashService visitorHashService;

    private ClickEventRecordingTask task;
    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        task = new ClickEventRecordingTask(clickEventRepository, shortUrlRepository, visitorHashService,
                fixedClock, new SimpleMeterRegistry());

        logAppender = new ListAppender<>();
        logAppender.start();
        Logger logger = (Logger) LoggerFactory.getLogger(ClickEventRecordingTask.class);
        logger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        Logger logger = (Logger) LoggerFactory.getLogger(ClickEventRecordingTask.class);
        logger.detachAppender(logAppender);
    }

    private ShortUrl someShortUrl() {
        return new ShortUrl(UUID.randomUUID(), "abc1234", "https://example.com", true, false, FIXED_NOW, null);
    }

    @Test
    void knownShortCode_persistsClickEventWithVisitorHash() {
        ShortUrl shortUrl = someShortUrl();
        when(shortUrlRepository.findByShortCode("abc1234")).thenReturn(Optional.of(shortUrl));
        when(visitorHashService.hash(CLIENT_IP, "Chrome")).thenReturn("deadbeef");

        ClickEventContext context = new ClickEventContext("abc1234", "https://ref.example.com", "Chrome", CLIENT_IP);
        task.recordAsync(context);

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        ClickEvent saved = captor.getValue();
        assertThat(saved.getShortUrlId()).isEqualTo(shortUrl.getId());
        assertThat(saved.getReferrer()).isEqualTo("https://ref.example.com");
        assertThat(saved.getUserAgentFamily()).isEqualTo("Chrome");
        assertThat(saved.getVisitorHash()).isEqualTo("deadbeef");
        assertThat(saved.getOccurredAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void unknownShortCode_dropsEventWithoutSaving() {
        when(shortUrlRepository.findByShortCode("missing")).thenReturn(Optional.empty());

        task.recordAsync(new ClickEventContext("missing", null, "Chrome", CLIENT_IP));

        verify(clickEventRepository, never()).save(any());
    }

    @Test
    void persistenceException_doesNotPropagate() {
        when(shortUrlRepository.findByShortCode("abc1234")).thenReturn(Optional.of(someShortUrl()));
        when(visitorHashService.hash(any(), any())).thenReturn("deadbeef");
        when(clickEventRepository.save(any())).thenThrow(new RuntimeException("db unavailable"));

        // Must not throw — an async task failure must never propagate.
        task.recordAsync(new ClickEventContext("abc1234", null, "Chrome", CLIENT_IP));
    }

    @Test
    void repositoryLookupException_doesNotPropagate() {
        when(shortUrlRepository.findByShortCode("abc1234")).thenThrow(new RuntimeException("db unavailable"));

        task.recordAsync(new ClickEventContext("abc1234", null, "Chrome", CLIENT_IP));

        verify(clickEventRepository, never()).save(any());
    }

    @Test
    void persistenceFailure_logsWithoutRawClientIp() {
        when(shortUrlRepository.findByShortCode("abc1234")).thenReturn(Optional.of(someShortUrl()));
        when(visitorHashService.hash(any(), any())).thenReturn("deadbeef");
        when(clickEventRepository.save(any())).thenThrow(new RuntimeException("db unavailable"));

        task.recordAsync(new ClickEventContext("abc1234", null, "Chrome", CLIENT_IP));

        assertThat(logAppender.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains(CLIENT_IP));
    }

    @Test
    void successfulRecording_logsWithoutRawClientIp() {
        when(shortUrlRepository.findByShortCode("abc1234")).thenReturn(Optional.of(someShortUrl()));
        when(visitorHashService.hash(any(), any())).thenReturn("deadbeef");

        task.recordAsync(new ClickEventContext("abc1234", null, "Chrome", CLIENT_IP));

        assertThat(logAppender.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains(CLIENT_IP));
    }
}
