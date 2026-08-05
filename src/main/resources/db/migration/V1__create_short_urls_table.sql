-- Baseline schema for short URL records.
-- Matches the approved data model in docs/architecture-decisions.md /
-- docs/task-decomposition.md. Note: no optimistic-locking column is present
-- here (that was explicitly dropped as unnecessary complexity per the
-- architecture review).

CREATE TABLE short_urls (
    id                 UUID PRIMARY KEY,
    short_code         VARCHAR(32)   NOT NULL,
    long_url           VARCHAR(2048) NOT NULL,
    active             BOOLEAN       NOT NULL DEFAULT TRUE,
    custom_alias_used  BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMPTZ   NOT NULL,
    expires_at         TIMESTAMPTZ,
    deactivated_at     TIMESTAMPTZ,
    CONSTRAINT uq_short_urls_short_code UNIQUE (short_code)
);

-- Partial index to support efficient lookups of links that have an
-- expiration set; omitted for rows where expires_at IS NULL (never expires).
CREATE INDEX idx_short_urls_expires_at
    ON short_urls (expires_at)
    WHERE expires_at IS NOT NULL;
