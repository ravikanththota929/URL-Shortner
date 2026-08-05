# Risks and Trade-offs

Consolidated, honest risk register for the URL Shortener prototype. Nothing here is hypothetical filler — every entry corresponds to a real, deliberate design decision or a real, disclosed validation gap elsewhere in this project's documentation.

## Technical Risks

| Risk | Detail | Mitigation |
|---|---|---|
| Unvalidated real-infrastructure behavior | No code path touching real PostgreSQL, real Redis, or Docker Compose has been executed against actual infrastructure — only reviewed statically and exercised against mocks (Docker unavailable in this environment) | Explicitly disclosed everywhere relevant (README, every AI log entry, this document); `docs/setup.md` gives exact Docker-enabled evaluator instructions to close this gap |
| Analytics query performance at scale | Raw `click_events` table aggregation (`COUNT`/`GROUP BY`) scales with row count; no pre-aggregation exists | Fully designed (not built) rollup-table solution in `docs/brownfield-scenario.md`; current MVP scale is small enough that this is a future-scale risk, not a current one |
| Rollup/derived-data drift (if the brownfield design is later built) | An incremental rollup could silently under-count if its write-path upsert fails independently of the raw insert | Design includes raw-table-as-authoritative + periodic reconciliation (see brownfield doc §12) |
| Accepted click-event data loss | No retry/outbox/dead-letter queue for async click recording; a rejected/failed/crash-interrupted event is permanently lost | Deliberate (ADR-010) — analytics is non-critical, aggregate data; monitored via `analytics.executor.rejected`/`analytics.persist.failure` counters |
| Cache-staleness race window | A concurrent reader could re-populate the cache with a just-deactivated (stale) value between the DB commit and the cache evict | Deliberate (ADR-011), bounded by cache TTL rather than eliminated by locking; deactivation is rare and low-impact |
| Fixed-window rate limiting | Permits some burst traffic clustered around a window boundary (vs. a sliding window) | Deliberate (ADR-008) — acceptable for MVP abuse-prevention goals; a sliding-window/token-bucket algorithm is a documented future option, not implemented |

## Operational Risks

| Risk | Detail | Mitigation |
|---|---|---|
| No CI/CD pipeline | No GitHub Actions or equivalent automated build/test/deploy pipeline exists | Explicitly out of scope for this ZIP-submitted assignment (no GitHub Actions required); `mvn clean verify` is the manual equivalent |
| No load/performance testing | No benchmark exists for redirect latency, analytics query time, or rate-limiter behavior under real concurrent load | Documented as a validation gap (this document, `docs/engineering-summary.md`); `redirect.latency`/`analytics.query.duration` are instrumented and ready for a future load-test pass |
| Unbounded operational growth of `click_events` | Append-only table with no retention/archival policy | Out of scope for the MVP; the brownfield rollup design partially addresses query cost but not storage growth itself — a future retention policy would need its own design |
| Autonomous background agent interference (encountered once during this project) | An unrelated IDE-installed modernization agent silently altered `pom.xml`/tests/docs during development | Incident fully documented (AI-003 in `docs/ai-collaboration-log.md`); watched for recurrence throughout the rest of the project; no further recurrence observed |

## Security Risks

| Risk | Detail | Mitigation |
|---|---|---|
| No authentication/authorization | `GET`/`DELETE` metadata, deactivate, and analytics endpoints are entirely unauthenticated | Explicit, accepted MVP decision (ADR-003); documented prominently in README "Security Considerations"; not production-ready as-is |
| Open redirect by design | The service will redirect to any `http(s)` URL supplied at creation time, with no destination-reputation checking | Inherent to what a URL shortener does; documented as a real abuse surface, not a bug; out of scope per ADR-007 (server-side SSRF does not apply since the service never fetches the destination itself) |
| Rate-limit fail-open | If Redis is unreachable, the creation rate limiter allows all requests rather than blocking them | Deliberate (ADR-008/ADR-009) — a rate-limiter outage must never block legitimate URL creation; accepted that abuse protection is temporarily reduced during a Redis outage |
| Idempotency-Key not implemented | Retried creation requests (e.g. after a client-side timeout) have no formal duplicate-submission protection beyond the existing `409` on duplicate custom alias | Fully designed future solution in `docs/ambiguous-scenario.md`; not implemented now, by explicit scope |
| Visitor-hash salt misconfiguration | If `app.analytics.visitor-hash-salt` were left at its dev-only default in a real deployment, visitor-hash privacy guarantees would be weaker than intended | `docker-compose.yml` requires `APP_ANALYTICS_VISITOR_HASH_SALT` with no fallback default (fails fast if unset) — see Feature 4 (AI-009) hardening |

## Performance Risks

| Risk | Detail | Mitigation |
|---|---|---|
| Analytics aggregation cost (see Technical Risks) | `COUNT DISTINCT visitor_hash` and multi-column `GROUP BY` queries do not scale sub-linearly with table size | See `docs/brownfield-scenario.md` for the full analysis and designed fix |
| Redis dependency latency on the redirect hot path | Every redirect attempts a Redis read before falling back to PostgreSQL; a slow-but-not-failing Redis (rather than a clean failure) is only bounded by the configured command timeout (200ms), not short-circuited immediately | Deliberate (ADR-009) — accepted for this scope; would need revisiting (e.g. a circuit breaker) for very high-QPS production use |
| No connection-pool/throughput tuning performed | Hikari/Lettuce pool sizes are framework defaults, never tuned against a real load profile | Explicit gap — no load testing has been performed (see Operational Risks) |

## Infrastructure Limitations

- No Docker, PostgreSQL, or Redis available in the development environment used to build this project — every infrastructure-dependent claim throughout this project's documentation is qualified accordingly.
- `Dockerfile`/`docker-compose.yml` are written and reviewed but never executed (build, health checks, inter-container networking all unverified in practice).
- Testcontainers-based integration tests (`FlywayMigrationIT`) exist but are excluded from the default test run by naming convention specifically because Docker is unavailable; they have never actually been run in this environment.

## Mitigations (Summary)

- Every unvalidated area is explicitly named, in this document and throughout the project, rather than assumed to work — no fabricated validation claims anywhere in `docs/ai-collaboration-log.md`.
- Every external dependency (PostgreSQL, Redis) has an explicit, tested (via mocks) degradation path — the system never silently corrupts data or hangs indefinitely when a dependency is unavailable.
- `docs/setup.md` gives exact, ready-to-run instructions for closing the infrastructure-validation gap on any Docker-enabled machine.
- Configuration is typed and validated (`@Validated` `@ConfigurationProperties`), so misconfiguration fails fast at startup rather than causing a silent runtime issue.

## Accepted Trade-offs

- Simplicity over maximal robustness: bounded timeout + fallback instead of a circuit breaker (ADR-009); a plain Redis counter instead of a dedicated rate-limiting library (ADR-008); no hard JaCoCo coverage gate (no pre-agreed target existed to gate against).
- Feature-sized commits/traceability over line-by-line granularity, after an explicit engineer-directed shift from task-based to feature-based execution.
- Local (mocked-dependency) validation over infrastructure validation, given the constraints of the development environment — accepted as the best achievable validation under the actual circumstances, not treated as equivalent to real-infrastructure validation.
- Deferred, designed-but-not-built solutions (Idempotency-Key, analytics rollup) over rushed, partial implementations under time pressure — each was judged better served by a clear design document than an incomplete or ambiguous implementation.
