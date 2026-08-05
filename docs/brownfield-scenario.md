# Brownfield Scenario — Analytics Query Performance at Scale

This is a **design exercise**. `click_daily_stats` is **not implemented** in this repository — this document analyzes the problem and designs the solution a follow-up engineering effort would build, using the real Feature 3 analytics implementation as the "existing system" being evolved.

## 1. Current Implementation

`GET /api/v1/urls/{shortCode}/analytics` (`AnalyticsService` + `ClickEventRepository`) computes every metric **on demand, directly from the raw `click_events` table**, for the requested date range:

- `totalClicks` — `COUNT(*)` over `click_events` filtered by `short_url_id` + `occurred_at` range.
- `uniqueVisitorsApprox` — `COUNT(DISTINCT visitor_hash)` over the same filter.
- `clicksByDay` — `GROUP BY date_trunc('day', occurred_at)`.
- `topReferrers` / `topUserAgents` — `GROUP BY referrer` / `GROUP BY user_agent_family`, `ORDER BY count DESC`, `LIMIT 10`.

`click_events` is append-only (one row per successful redirect, written asynchronously — see Feature 3 / ADR-010) with a single supporting index on `(short_url_id, occurred_at)`. This design was correct and sufficient for the MVP: it is simple, has one source of truth, and requires no write-path complexity beyond a single `INSERT`.

## 2. Problem Symptoms (Post-Production)

After the service has been running in production for some time on a handful of popular short codes:

- `GET /.../analytics` p95/p99 latency climbs from tens of milliseconds to multiple seconds for high-traffic short codes and/or wide date ranges (e.g. the full 90-day maximum).
- Database CPU and I/O utilization spikes noticeably whenever analytics traffic increases, out of proportion to the redirect traffic itself.
- `analytics.query.duration` (already instrumented — see README "Observability") shows a growing long tail correlated with `click_events` table size, not with request volume.
- PostgreSQL's `pg_stat_statements` (if enabled) would show the four aggregation queries in `ClickEventRepository` at or near the top by total time and by mean time per call.

## 3. Performance Bottleneck

Every analytics request performs **on-the-fly aggregation over a range of raw event rows**, scanning (via the `(short_url_id, occurred_at)` index) every row for that short code within the date range, then grouping/sorting in the database engine. As `click_events` grows from thousands to tens or hundreds of millions of rows (realistic for a popular link over months), the *number of rows the index range-scan must touch and aggregate* grows roughly linearly with traffic volume and range width — there is no pre-computation, so cost is paid fresh on every single request, including repeated requests for the same, already-computed-many-times range.

## 4. Why `GROUP BY` Over Millions of Rows Becomes Expensive

- An index range scan on `(short_url_id, occurred_at)` still has to **read every matching row** (not just count them) to compute `COUNT`, `COUNT DISTINCT`, and grouped sums — there is no way to shortcut a `GROUP BY`/aggregate without visiting each contributing row at least once, regardless of indexing.
- `COUNT(DISTINCT visitor_hash)` is particularly costly: PostgreSQL typically implements this via a sort/hash-based deduplication over all matching rows, which is memory- and CPU-intensive as row counts grow, and does not benefit from the `(short_url_id, occurred_at)` index for the distinctness step itself.
- The two `GROUP BY referrer` / `GROUP BY user_agent_family` top-N queries group by columns **not present in the leading index**, so PostgreSQL must either build a hash table over all matching rows (memory-bound) or sort them (I/O-bound) before it can apply `ORDER BY count DESC LIMIT 10` — the `LIMIT` only reduces the *output*, not the *input scanned*.
- Popular short codes accumulate a highly skewed row distribution (a handful of codes with millions of events, the long tail with very few) — exactly the pattern that turns "fine on average" into "a production incident for the popular ones," since analytics is disproportionately requested for exactly those popular codes (dashboard/reporting use cases).
- Wider date ranges (up to the allowed 90 days) compound this linearly — a 90-day query for a high-traffic code touches roughly 90x the rows of a 1-day query for the same code.

## 5. Measurements / Expected Impact

No real measurement was performed (no production deployment, no seeded large dataset, no Docker/PostgreSQL available in this environment — consistent with every other infrastructure-validation disclosure in this project). The *expected* impact, based on the query shapes above and standard PostgreSQL aggregate-query behavior, is:

- Query cost scaling roughly linearly with `(rows in range)`, which itself scales with `(click rate) × (range width in days)` for a given short code.
- A popular short code (e.g. 100k clicks/day) queried over a 90-day range implies scanning ~9M rows per analytics request — at that scale, sub-second response times are unlikely without pre-aggregation, and repeated requests for the same range recompute identical work every time.
- Disproportionate impact on the database shared with the write path (redirect creates click events) and the read path (metadata lookups) — a slow analytics query is not isolated; it consumes the same connection pool and I/O capacity as the redirect hot path.

## 6. Alternative Solutions Considered

| Option | Assessment |
|---|---|
| **Better indexes** (e.g. adding `referrer`/`user_agent_family` to a composite index, partial indexes) | Helps the top-N queries somewhat (avoids a full sort for grouping in some cases) but does **not** address the fundamental issue: aggregation still requires visiting every row in the date range; does nothing for `COUNT`/`COUNT DISTINCT` scaling with row count. Cheap to try, insufficient alone. |
| **Materialized views** | Would need one view per meaningful (short code × day) grouping to be useful, refreshed periodically (`REFRESH MATERIALIZED VIEW`) — but a `REFRESH` is an all-or-nothing, table-level operation (or `CONCURRENTLY`, which still recomputes the whole view), which does not scale well to "one view serving many short codes with independent, continuously-arriving data." A poor fit for a per-key, continuously-updated aggregate. |
| **Redis caching of analytics responses** | Would reduce *repeated* identical queries but does nothing for the *first* (cold) query for a given range, does not solve the underlying aggregation cost, adds cache-invalidation complexity (when does a cached analytics response become stale as new clicks arrive?), and reintroduces the "Redis is never the source of truth" tension for what would now effectively be the only fast path. Complementary at best, not a replacement for pre-aggregation. |
| **Rollup table (`click_daily_stats`)** | Precomputes and incrementally maintains per-(short code, day) aggregates as click events are recorded, so analytics reads become simple, small-row-count lookups instead of full-range aggregations. Directly addresses the root cause (aggregation cost moves from read-time to write-time, amortized over the async click-recording path that already exists). Requires a schema migration and a write-path change. |
| **ClickHouse (or another OLAP store)** | The "correct" solution at true internet scale — columnar storage and vectorized aggregation are purpose-built for exactly this workload. Rejected for *this* scenario as disproportionate: it introduces an entirely new infrastructure dependency, a second data store to keep in sync, new operational burden (backup, monitoring, upgrade path), and a new failure mode — not justified until PostgreSQL rollups are demonstrated insufficient. Documented here as the natural next step if `click_daily_stats` itself is later outgrown. |
| **Background aggregation job (scheduled batch recompute)** | Similar benefit to a rollup table but computed periodically (e.g. hourly cron) rather than incrementally on write. Simpler to implement than incremental rollups, but introduces a lag window (data up to N minutes/hours stale) and a recompute cost that itself scales with data volume over time (each run re-scans some window). Considered a reasonable fallback if incremental rollup maintenance proves too complex, but incremental update was chosen as the primary design since the async click-recording path already exists as a natural place to hook in. |

## 7. Chosen Solution: `click_daily_stats` Rollup Table

A per-(short URL, day) pre-aggregated rollup table, maintained incrementally as click events are recorded, with the analytics API reading from it first and falling back to (or being validated against) the raw `click_events` table.

### Design

- **Schema (design only, not migrated):**
  ```sql
  CREATE TABLE click_daily_stats (
      short_url_id   UUID NOT NULL,
      day            DATE NOT NULL,
      click_count    BIGINT NOT NULL DEFAULT 0,
      -- Top referrers/user agents are NOT stored per-day at full fidelity in
      -- this rollup (that would require a separate rollup dimension table);
      -- v1 of the rollup accelerates totalClicks/clicksByDay only. Top-N
      -- referrer/UA queries continue to read click_events directly, since
      -- they are comparatively cheaper (bounded by LIMIT 10 output) and rarer
      -- to be the dominant cost driver in practice.
      PRIMARY KEY (short_url_id, day)
  );
  ```
- **Write path — append/update daily aggregates:** `ClickEventRecordingTask` (already the single place a click event is persisted, on the existing bounded async executor) additionally performs an upsert: `INSERT INTO click_daily_stats (short_url_id, day, click_count) VALUES (?, ?, 1) ON CONFLICT (short_url_id, day) DO UPDATE SET click_count = click_daily_stats.click_count + 1`. This is a single additional statement per click event, on the same async thread that already writes `click_events` — no new infrastructure, no new scheduled job, no new failure mode beyond what already exists (accepted click-event loss under crash/queue-full, per ADR-010, now also applies consistently to the rollup row).
- **Read path — rollup first, raw table remains authoritative:** `AnalyticsService` queries `click_daily_stats` for `clicksByDay`/`totalClicks` (`SUM(click_count)` over the requested day range — a `PRIMARY KEY`-scoped range scan over a table with one row per short-code-day, orders of magnitude smaller than the raw event count). `click_events` remains the **single source of truth**: `click_daily_stats` is a derived, rebuildable cache of it, never an independent record. If a rollup row is ever found to disagree with a raw recount (see Validation Strategy), the raw table wins and the rollup is corrected — never the reverse.
- **Top-N queries (referrers/user agents) are explicitly out of scope for v1 of this rollup** — they continue to query `click_events` directly. This is intentionally incremental: it addresses the highest-value, cheapest-to-fix aggregation (`totalClicks`/`clicksByDay`, and by extension the bulk of `COUNT`/`GROUP BY day` cost) without expanding write-path complexity further in the first iteration.

## 8. Architecture Before

```mermaid
flowchart LR
    Redirect[Successful Redirect] -->|async| ClickEvents[(click_events\nraw, append-only)]
    Analytics[GET .../analytics] -->|"COUNT / GROUP BY\nover full date range"| ClickEvents
```

Every analytics request pays the full aggregation cost, regardless of how many times the same range has already been requested.

## 9. Architecture After

```mermaid
flowchart LR
    Redirect[Successful Redirect] -->|async| ClickEvents[(click_events\nraw, append-only, source of truth)]
    Redirect -->|async upsert, same task| Rollup[(click_daily_stats\nderived, rebuildable)]
    Analytics[GET .../analytics] -->|"SUM over day range\n(totalClicks, clicksByDay)"| Rollup
    Analytics -->|"top-N referrers/user agents\n(unchanged, v1 scope)"| ClickEvents
    Rollup -.->|"reconciliation / rebuild\nif drift detected"| ClickEvents
```

`click_events` remains authoritative; `click_daily_stats` is an accelerator that can always be dropped and rebuilt from it.

## 10. Trade-offs

- **Write amplification:** one additional upsert per click event on the async executor. Given click recording is already async and non-blocking (ADR-010), this does not affect redirect latency, but it does increase total async-thread work and total write volume to PostgreSQL.
- **Eventual consistency window:** because the rollup update happens on the same async task as the raw insert (not the same transaction as the redirect), there is a brief window where `click_events` has a row the rollup hasn't reflected yet — acceptable for analytics (non-critical, already-async data), consistent with the existing accepted-loss posture in ADR-010.
- **Reduced granularity:** the rollup only accelerates day-level totals; per-referrer/per-UA breakdowns and any future finer-grained slicing still cost what they cost today. A deliberate, incremental trade-off rather than building a fully general OLAP-style cube.
- **Two tables to reason about instead of one:** developers must remember `click_daily_stats` is derived, not authoritative — documented here and would need equally clear code comments/tests to prevent future drift in intent.

## 11. Migration Strategy

1. Add a new Flyway migration (`V3__create_click_daily_stats_table.sql`) creating the table as specified above — additive only, no changes to `click_events` or `short_urls`.
2. Backfill: a one-time batch job (`INSERT INTO click_daily_stats SELECT short_url_id, date_trunc('day', occurred_at)::date, COUNT(*) FROM click_events GROUP BY 1, 2 ON CONFLICT DO UPDATE ...`) populates history for all existing data. Run once, out of band (not part of application startup), ideally during a low-traffic window, with progress logging since it is itself a full-table aggregation (a one-time cost, not a recurring one).
3. Deploy the updated `ClickEventRecordingTask` (adds the upsert) and `AnalyticsService` (reads from the rollup) together, behind a feature flag/config toggle (`app.analytics.use-rollup: true/false`) so the read-path change can be reverted independently of the write-path change if a problem is found.
4. Monitor `analytics.query.duration` before/after to confirm the expected improvement; keep both code paths available for one release cycle before removing the raw-aggregation read path as dead code.

## 12. Validation Strategy

- **Correctness:** for a sample of short codes and date ranges, compare `click_daily_stats`-derived totals against a fresh raw `COUNT`/`GROUP BY` over `click_events` for the same range — they must match exactly (the rollup is a cache of the raw data, not an approximation, unlike the visitor-hash-based unique-visitor estimate). Automated as a scheduled reconciliation check (or a one-off migration-verification script), not a request-time check (that would defeat the performance purpose).
- **Performance:** before/after benchmark using a seeded large synthetic dataset (e.g. a script generating millions of `click_events` rows for a few short codes across a wide date range) — measure `analytics.query.duration` p50/p95/p99 for representative queries against the old raw-aggregation path and the new rollup path. Requires a real PostgreSQL instance (Docker) — not executable in the current restricted local environment, consistent with every other infrastructure-validation gap already disclosed in this project.
- **Regression:** existing `AnalyticsServiceTest`/`AnalyticsControllerTest` assertions (date-range defaulting/validation, 404/400 mapping, response shape) must continue to pass unchanged — the rollup changes *how* `totalClicks`/`clicksByDay` are computed, not the API contract.
- **Load:** confirm the additional per-click upsert does not cause the bounded async executor's queue to fill up under realistic click-rate load (watch `analytics.executor.rejected`) — if it does, the executor sizing (`app.click-events.executor.*`) would need revisiting as part of this change, not treated as a separate, unrelated problem.

## 13. Risks

- **Rollup/raw drift:** if the upsert fails independently of the raw insert (e.g. a transient error on the rollup statement specifically), the rollup silently under-counts relative to the raw table. Mitigated by treating the raw table as always-authoritative and running periodic reconciliation (see Validation Strategy); a persistent drift-detection metric (`analytics.rollup.drift`) would be a reasonable addition when this is actually implemented.
- **Backfill correctness on very large tables:** the one-time backfill is itself an expensive full-table aggregation — if run naively against a huge production `click_events` table, it could itself cause the same kind of load spike this change is meant to prevent. Should be chunked (e.g. by short-code ID range or by month) rather than run as one unbounded query.
- **Silent staleness if the write-path upsert is ever accidentally removed** (e.g. during an unrelated refactor of `ClickEventRecordingTask`) — the rollup would quietly stop advancing while `click_events` keeps growing, and analytics would appear to work (fast, but wrong) until someone notices the numbers have stopped changing. Mitigated by a test asserting the upsert is invoked whenever a click event is recorded.

## 14. Rollback Plan

Because the rollup is purely additive and the read path is toggled behind `app.analytics.use-rollup`:

1. Set `app.analytics.use-rollup: false` (or revert the deploy) to immediately return to raw-table aggregation with no schema change required — the safest, fastest rollback.
2. If the write-path upsert itself is suspected of causing problems (e.g. lock contention, executor saturation), it can be disabled independently (a second toggle, or simply reverting `ClickEventRecordingTask`) without touching the read path, since a stale-but-present rollup is still safely ignorable while `use-rollup` is `false`.
3. The `click_daily_stats` table itself never needs to be dropped as part of a rollback — it can be left in place (harmless, unused) and either backfilled again later or dropped in a clean, separate migration once the rollback decision is confirmed to be permanent.
