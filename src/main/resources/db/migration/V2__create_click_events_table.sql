-- Append-only click event log for redirect analytics (Feature 3).
-- Each row represents a single successful redirect. No updates or deletes
-- are expected against this table by the application — it is intentionally
-- append-only. No rollup/aggregate table is introduced yet; that is the
-- planned brownfield performance-improvement scenario for a later feature,
-- which needs this raw-event baseline to meaningfully improve upon.

CREATE TABLE click_events (
    id                 UUID PRIMARY KEY,
    short_url_id       UUID NOT NULL,
    occurred_at        TIMESTAMPTZ NOT NULL,
    referrer           VARCHAR(512),
    user_agent_family  VARCHAR(128),
    visitor_hash       CHAR(64),
    CONSTRAINT fk_click_events_short_url
        FOREIGN KEY (short_url_id) REFERENCES short_urls (id)
);

-- Supports the query pattern every analytics aggregation in this feature
-- relies on: "all clicks for this short URL within a date range".
CREATE INDEX idx_click_events_short_url_id_occurred_at
    ON click_events (short_url_id, occurred_at);
