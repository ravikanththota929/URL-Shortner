package com.urlshortener.repository;

import com.urlshortener.domain.ClickEvent;
import com.urlshortener.repository.projection.DailyClickCount;
import com.urlshortener.repository.projection.ValueCount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * All aggregation queries here are bounded (a short URL id + date range, and
 * a {@code LIMIT} for the top-N queries) and run entirely in PostgreSQL —
 * no click events are ever loaded into Java memory for aggregation.
 *
 * <p><b>Not yet validated against a real PostgreSQL instance</b> — Docker is
 * unavailable on this development machine (see docs/architecture-decisions.md
 * ADR-014). The native SQL below is written carefully but is an explicit,
 * disclosed risk until run on a Docker-enabled machine (see AI-008).
 */
public interface ClickEventRepository extends JpaRepository<ClickEvent, UUID> {

    @Query("SELECT COUNT(c) FROM ClickEvent c " +
            "WHERE c.shortUrlId = :shortUrlId AND c.occurredAt >= :from AND c.occurredAt < :to")
    long countByShortUrlIdAndOccurredAtBetween(@Param("shortUrlId") UUID shortUrlId,
                                                @Param("from") Instant from,
                                                @Param("to") Instant to);

    @Query("SELECT COUNT(DISTINCT c.visitorHash) FROM ClickEvent c " +
            "WHERE c.shortUrlId = :shortUrlId AND c.occurredAt >= :from AND c.occurredAt < :to " +
            "AND c.visitorHash IS NOT NULL")
    long countDistinctVisitorHashes(@Param("shortUrlId") UUID shortUrlId,
                                     @Param("from") Instant from,
                                     @Param("to") Instant to);

    @Query(value = "SELECT CAST(date_trunc('day', occurred_at) AS date) AS day, COUNT(*) AS clickCount " +
            "FROM click_events " +
            "WHERE short_url_id = :shortUrlId AND occurred_at >= :from AND occurred_at < :to " +
            "GROUP BY day ORDER BY day",
            nativeQuery = true)
    List<DailyClickCount> countClicksByDay(@Param("shortUrlId") UUID shortUrlId,
                                            @Param("from") Instant from,
                                            @Param("to") Instant to);

    @Query(value = "SELECT referrer AS value, COUNT(*) AS clickCount " +
            "FROM click_events " +
            "WHERE short_url_id = :shortUrlId AND occurred_at >= :from AND occurred_at < :to " +
            "AND referrer IS NOT NULL AND referrer <> '' " +
            "GROUP BY referrer ORDER BY clickCount DESC, referrer ASC " +
            "LIMIT :limit",
            nativeQuery = true)
    List<ValueCount> topReferrers(@Param("shortUrlId") UUID shortUrlId,
                                   @Param("from") Instant from,
                                   @Param("to") Instant to,
                                   @Param("limit") int limit);

    @Query(value = "SELECT user_agent_family AS value, COUNT(*) AS clickCount " +
            "FROM click_events " +
            "WHERE short_url_id = :shortUrlId AND occurred_at >= :from AND occurred_at < :to " +
            "AND user_agent_family IS NOT NULL AND user_agent_family <> '' " +
            "GROUP BY user_agent_family ORDER BY clickCount DESC, user_agent_family ASC " +
            "LIMIT :limit",
            nativeQuery = true)
    List<ValueCount> topUserAgentFamilies(@Param("shortUrlId") UUID shortUrlId,
                                           @Param("from") Instant from,
                                           @Param("to") Instant to,
                                           @Param("limit") int limit);
}
