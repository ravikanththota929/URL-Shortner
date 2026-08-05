package com.urlshortener.service;

import com.urlshortener.domain.ClickEvent;
import com.urlshortener.domain.ShortUrl;
import com.urlshortener.repository.ClickEventRepository;
import com.urlshortener.repository.ShortUrlRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Performs the actual (asynchronous) click-event persistence. Runs on the
 * dedicated bounded executor configured in {@code AsyncConfig}.
 *
 * <p><b>Accepted data-loss trade-off:</b> there is no retry, outbox, message
 * broker, or dead-letter queue in this MVP. If persistence fails (or the
 * application crashes before this task runs), the click event is
 * permanently lost — logged and counted, never retried. This is deliberate:
 * click analytics is non-critical, aggregate data, not a financial ledger
 * (see AI-008 / docs/ai-collaboration-log.md).
 */
@Component
public class ClickEventRecordingTask {

    private static final Logger log = LoggerFactory.getLogger(ClickEventRecordingTask.class);

    private final ClickEventRepository clickEventRepository;
    private final ShortUrlRepository shortUrlRepository;
    private final VisitorHashService visitorHashService;
    private final Clock clock;
    private final Counter persistSuccessCounter;
    private final Counter persistFailureCounter;

    public ClickEventRecordingTask(ClickEventRepository clickEventRepository,
                                    ShortUrlRepository shortUrlRepository,
                                    VisitorHashService visitorHashService,
                                    Clock clock,
                                    MeterRegistry meterRegistry) {
        this.clickEventRepository = clickEventRepository;
        this.shortUrlRepository = shortUrlRepository;
        this.visitorHashService = visitorHashService;
        this.clock = clock;
        this.persistSuccessCounter = Counter.builder("analytics.persist.success").register(meterRegistry);
        this.persistFailureCounter = Counter.builder("analytics.persist.failure").register(meterRegistry);
    }

    @Async
    public void recordAsync(ClickEventContext context) {
        try {
            Optional<ShortUrl> shortUrl = shortUrlRepository.findByShortCode(context.shortCode());
            if (shortUrl.isEmpty()) {
                // Extremely unlikely race (short code removed between the
                // redirect and this async task running) — drop, no retry.
                log.warn("Click event dropped: short code no longer exists [shortCode={}]", context.shortCode());
                persistFailureCounter.increment();
                return;
            }

            String visitorHash = visitorHashService.hash(context.clientIp(), context.userAgentFamily());
            ClickEvent event = new ClickEvent(
                    UUID.randomUUID(),
                    shortUrl.get().getId(),
                    clock.instant(),
                    context.referrer(),
                    context.userAgentFamily(),
                    visitorHash);

            clickEventRepository.save(event);
            persistSuccessCounter.increment();
        } catch (Exception e) {
            // Expected persistence failure (e.g. database unavailable) —
            // logged without a stack trace, no raw IP, no long URL; dropped
            // with no retry per the accepted MVP trade-off documented above.
            log.warn("Click event persistence failed, dropping event [shortCode={}, reason={}]",
                    context.shortCode(), e.getMessage());
            persistFailureCounter.increment();
        }
    }
}
