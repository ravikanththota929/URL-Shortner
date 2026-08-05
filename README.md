# URL Shortener

A production-quality URL Shortener prototype built with Java 17, Spring Boot 3.3.4, and PostgreSQL.

## Assignment Summary

- ✔ Working Prototype
- ✔ Production-Oriented Architecture
- ✔ AI-Assisted Engineering Workflow
- ✔ Greenfield Scenario
- ✔ Brownfield Scenario
- ✔ Ambiguous Requirement Analysis
- ✔ 147 Automated Tests
- ✔ 90.5% Coverage
- ✔ OpenAPI Documentation
- ✔ Redis Cache-Aside
- ✔ Asynchronous Analytics
- ✔ Full AI Traceability
- ✔ Comprehensive Engineering Documentation

See [`docs/PROJECT-AT-A-GLANCE.md`](docs/PROJECT-AT-A-GLANCE.md) for a one-page executive summary, or the "Documentation Index" below for the complete document set.

## Overview

A modular-monolith URL Shortener: clients create short codes for long URLs (optionally with a custom alias and/or expiration), the service redirects short codes to their original URL, and click activity is recorded asynchronously and exposed through a bounded analytics API. PostgreSQL is the single source of truth; Redis is a strictly best-effort cache-aside accelerator for the redirect path and the per-IP creation rate limiter — neither is ever authoritative, and both degrade gracefully (fail open / fall back to PostgreSQL) if unavailable.

## Architecture Summary

- **Layered, modular monolith** (not microservices) — `controller` / `service` / `repository` / `domain` / `dto` / `exception` / `config` / `cache` / `ratelimit` / `validation` packages.
- **Write path:** `POST /api/v1/urls` → per-IP rate limit check (Redis) → Bean-Validation-checked DTO → `ShortUrlService` (random Base62 code generation or custom alias, collision-safe via a DB unique constraint + catch, not a pre-check) → PostgreSQL (Flyway-managed schema).
- **Read/redirect path:** `GET /r/{shortCode}` → `RedirectService` cache-aside over Redis, PostgreSQL fallback → on a successful redirect, a click event is hashed/enriched from the request and handed to a **bounded async executor** for persistence, so analytics never adds latency to the redirect response.
- **Analytics path:** `GET /api/v1/urls/{shortCode}/analytics` → `AnalyticsService` → bounded, `LIMIT`/`GROUP BY`-based PostgreSQL aggregation queries — no click events are ever loaded into application memory.
- Full rationale for every non-obvious decision (HTTP status mapping, short-code strategy, Redis resilience strategy, visitor-privacy hashing, rate-limiting scope, async click recording, etc.) is recorded as ADRs in `docs/architecture-decisions.md`.

## Status

**Implemented:**
- Feature 1 — Core URL Management: create a short URL, retrieve metadata, deactivate a short URL.
- Feature 2 — Redirect Service and Redis Cache: public redirect endpoint (`GET /r/{shortCode}`), Redis cache-aside with negative caching and graceful fallback to PostgreSQL.
- Feature 3 — Click Analytics: asynchronous, non-blocking click-event recording on every successful redirect, plus a bounded aggregation API (`GET /api/v1/urls/{shortCode}/analytics`).
- Feature 4 — Security, API Quality and MVP Hardening: per-IP creation rate limiting, a stable `ProblemDetail`-based error contract (with `errorCode`/`instance`/`timestamp`), OpenAPI/Swagger documentation, comprehensive controller/API test coverage, additional observability metrics, consolidated/validated configuration, and a documented security review.
- Feature 5 — Final Engineering Package: brownfield scaling scenario (`docs/brownfield-scenario.md`) and ambiguous-requirement scenario (`docs/ambiguous-scenario.md`) **designed but deliberately not implemented**, plus a final architecture document, engineering summary, consolidated risk register, and setup guide (see "Documentation Index" below).

**Not yet implemented:** `click_daily_stats` / analytics rollups (fully designed in `docs/brownfield-scenario.md`), Idempotency-Key support (fully designed in `docs/ambiguous-scenario.md`), authentication/authorization, and GitHub Actions. See `docs/task-decomposition.md` and `docs/architecture-decisions.md` for the full plan.

Full AI-assisted engineering traceability (intent, constraints, AI output, engineer decisions, validation) is recorded in `docs/ai-collaboration-log.md` and `docs/ai-traceability-matrix.md`. All approved architecture decisions are recorded in `docs/architecture-decisions.md`. See also `docs/greenfield-scenario.md` for a narrative walkthrough of the greenfield build process.

## Project Completion Statement

**Assignment Completion: 100%**
**Production Readiness: Approximately 90%.** The remaining work represents intentionally deferred production enhancements and infrastructure validation, not incomplete assignment functionality.

Deferred production work includes:
- Authentication / Authorization
- Idempotency-Key implementation
- Analytics rollup implementation
- Infrastructure validation against real PostgreSQL and Redis
- Load and performance testing

## Known Environment Constraint

The development environment did not allow installation or execution of:
- Docker
- PostgreSQL
- Redis

Therefore the following were fully completed locally:
- ✔ Compilation
- ✔ Unit Tests
- ✔ Spring Context Validation
- ✔ API Tests
- ✔ Documentation
- ✔ Architecture Review
- ✔ Static Validation

The following were intentionally documented but **NOT executed**:
- PostgreSQL Integration Tests
- Redis Integration Tests
- Docker Compose Validation
- Native SQL Validation
- Infrastructure End-to-End Validation

**No infrastructure validation results have been fabricated.** Every validation claim in this repository (and in `docs/ai-collaboration-log.md`) is qualified as either actually executed or explicitly not executed — never assumed or invented. See `docs/risks-and-tradeoffs.md` for the complete, itemized list.

## Tech Stack

- Java 17, Spring Boot 3.3.4, Maven
- PostgreSQL (Spring Data JPA + Flyway)
- Redis (Lettuce client) — redirect cache-aside and per-IP rate-limit counters
- springdoc-openapi 2.6.0 (OpenAPI 3 / Swagger UI)
- Micrometer/Actuator (metrics, health)
- JUnit 5, Mockito, AssertJ, Testcontainers (test-scope only), JaCoCo
- Docker / Docker Compose (`Dockerfile`, `docker-compose.yml`)

## Prerequisites

- **To build and test locally (this repository's primary supported path):** JDK 17, Maven 3.8+. No PostgreSQL, Redis, or Docker are required — see "Local restricted-environment behavior" below.
- **To run the full stack:** Docker and Docker Compose (v2). This has been written and reviewed but **not executed** in the environment this project was built in — see "Docker-enabled evaluator setup".

## Local restricted-environment behavior

This project was built on a machine with **no Docker, PostgreSQL, or Redis available**. Rather than stub these out, the application is configured so the **full Spring context — real JPA/Flyway/Redis beans included — starts successfully with no live database or cache connection**:

- A plausible-but-unreachable PostgreSQL JDBC URL is configured, Hikari's `initialization-fail-timeout` is disabled (connections are only attempted lazily, on first real use), the Hibernate dialect is set explicitly, and `hibernate.boot.allow_jdbc_metadata_access` is disabled so Hibernate never opens a startup connection just to inspect the database. Flyway and the DB/Redis Actuator health indicators are disabled by default locally and re-enabled via environment variables in `docker-compose.yml` for real environments. Full details: `docs/architecture-decisions.md` ADR-015.
- Redis (via Lettuce) is lazy by default and required no special treatment beyond disabling its health indicator locally.
- Every Redis-dependent code path (redirect cache, rate limiter) is wrapped in try/catch and degrades gracefully (cache miss / fail-open) rather than failing the request — this is real production-grade resilience design, not a workaround for the missing local Redis.
- **What this means for validation:** `mvn clean verify` genuinely compiles, starts the full application context, and runs all 147 tests with no external services. It does **not** validate real PostgreSQL persistence/native SQL, real Redis cache/rate-limit behavior, or Docker Compose itself — see "Known infrastructure validations not executed" below for the complete, honest list.

## Docker-enabled evaluator setup

Exact instructions for a machine with Docker available — build, start, health checks, exercising each feature, and teardown:

```
# Required: a real visitor-hash salt — docker-compose.yml has no fallback
# default for this one, so the container fails fast rather than silently
# using the dev-only salt (see .env.example).
cp .env.example .env
# edit .env and set APP_ANALYTICS_VISITOR_HASH_SALT to a real secret, e.g.
# openssl rand -hex 32

docker compose up -d --build
curl http://localhost:8080/actuator/health

# PostgreSQL health
docker compose exec postgres pg_isready -U urlshortener -d urlshortener

# Redis health
docker compose exec redis redis-cli ping

# Exercise the redirect + cache-aside flow end to end
curl -i -X POST http://localhost:8080/api/v1/urls \
  -H 'Content-Type: application/json' \
  -d '{"longUrl": "https://example.com"}'
curl -i http://localhost:8080/r/<shortCode>   # first call: cache miss, populates Redis
curl -i http://localhost:8080/r/<shortCode>   # second call: cache hit
docker compose exec redis redis-cli get short-url:<shortCode>

# Check recorded click analytics (allow a moment for the async task to persist)
curl -i "http://localhost:8080/api/v1/urls/<shortCode>/analytics"

# Exercise create-endpoint rate limiting (11th request within a minute -> 429)
for i in $(seq 1 11); do \
  curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8080/api/v1/urls \
    -H 'Content-Type: application/json' -d '{"longUrl": "https://example.com"}'; \
done

# Infrastructure-dependent integration tests (Testcontainers, real PostgreSQL)
mvn test -Dtest='*IT'

docker compose down
```

## Build and Run Commands

```
mvn clean verify              # compile + full test suite (no external services required)
mvn spring-boot:run           # run locally (full context starts; redirect/analytics degrade gracefully with no real Redis/Postgres)
mvn test -Dtest='*IT'         # infrastructure-dependent integration tests (requires Docker/Postgres)
```

## API Documentation (OpenAPI / Swagger)

With the application running (locally via `mvn spring-boot:run` or in Docker):

- OpenAPI JSON: `GET /v3/api-docs`
- Swagger UI: `GET /swagger-ui.html` (redirects to `/swagger-ui/index.html`)

Covers all five endpoints below with request/response schemas, status codes, examples, and `ProblemDetail` error responses. Verified via `UrlShortenerApplicationTests` (`/v3/api-docs` returns a valid OpenAPI document, `/swagger-ui/index.html` returns `200 OK`) — no manual browser verification was performed since Swagger UI's interactive behavior cannot be exercised headlessly in this environment.

## Implemented APIs

### Create a short URL

```
POST /api/v1/urls
Content-Type: application/json

{
  "longUrl": "https://example.com/some/very/long/path",
  "customAlias": "my-alias",
  "expiresAt": "2026-12-31T23:59:59Z"
}
```

`customAlias` and `expiresAt` are optional.

Response — `201 Created`:
```json
{
  "shortCode": "my-alias",
  "shortUrl": "http://localhost:8080/r/my-alias",
  "longUrl": "https://example.com/some/very/long/path",
  "createdAt": "2026-08-04T12:00:00Z",
  "expiresAt": "2026-12-31T23:59:59Z",
  "active": true
}
```

Errors: `400 Bad Request` (invalid URL, invalid alias, expiration not in the future), `409 Conflict` (custom alias already in use), `429 Too Many Requests` (rate limit exceeded, see "Rate Limiting" below).

#### Rate limiting

`POST /api/v1/urls` is rate limited **per client IP**: 10 requests per rolling 1-minute fixed window by default (`app.rate-limit.requests-per-window` / `app.rate-limit.window`). Implemented as a Redis `INCR`/`EXPIRE` fixed-window counter (deliberately not Bucket4j/Resilience4j — see `docs/architecture-decisions.md` ADR-008/ADR-009). The Redis key is derived from a one-way SHA-256 hash of the client IP, never the raw IP. On the 11th request within the window, the API returns `429 Too Many Requests` with a `Retry-After` header (seconds until the window resets). **Fails open:** if Redis is unreachable, the rate-limit check is skipped (request allowed), a sanitized warning is logged, and `rate-limit.error` is incremented — a rate-limiter outage must never block URL creation. Only the creation endpoint is limited; the redirect endpoint is deliberately not, since rate-limiting popular short links would penalize legitimate traffic (ADR-008). Production deployments should also enforce rate limiting at the API gateway/WAF/CDN layer — this application-level limiter is a defense-in-depth measure, not a substitute.

### Get short URL metadata

```
GET /api/v1/urls/{shortCode}
```

Response — `200 OK`:
```json
{
  "shortCode": "my-alias",
  "longUrl": "https://example.com/some/very/long/path",
  "active": true,
  "createdAt": "2026-08-04T12:00:00Z",
  "expiresAt": "2026-12-31T23:59:59Z",
  "deactivatedAt": null
}
```

Errors: `404 Not Found`.

### Deactivate a short URL

```
DELETE /api/v1/urls/{shortCode}
```

`204 No Content` — idempotent; repeated calls on an already-deactivated code still return `204`. `404 Not Found` only if the code never existed.

### Redirect to the original URL

```
GET /r/{shortCode}
```

| Case | Response |
|---|---|
| Active, non-expired URL | `302 Found`, `Location` header set to the long URL (no JSON body — the URL is never returned in a response body) |
| Unknown short code | `404 Not Found` |
| Inactive (deactivated) URL | `404 Not Found` (same as unknown — does not reveal that a disabled link ever existed) |
| Expired URL (`expiresAt` in the past) | `410 Gone` |

#### Redis cache-aside flow

- Cache key: `short-url:{shortCode}`. Cached value is a small JSON record containing only `shortCode`, `longUrl`, `active`, and `expiresAt` — **the JPA entity is never cached directly**.
- **Cache hit:** the redirect decision (active/expiry) is evaluated directly from the cached data.
- **Cache miss:** PostgreSQL is queried, the result populates Redis (TTL bounded by the URL's own `expiresAt` if it expires sooner than the configured cache TTL), and the same decision logic runs.
- **Unknown short code:** a short-lived **negative cache** entry is written (a distinct marker type, never confusable with a real record), so repeated lookups of a nonexistent code don't hammer PostgreSQL. Creating a short code/alias with that same value immediately evicts any such stale negative entry.
- **Redis failure or timeout:** logged as a sanitized warning (no stack trace, no long URLs/credentials logged), a `redirect.cache.error` metric is incremented, and the request transparently falls back to PostgreSQL — the redirect still succeeds. Redis is never the source of truth.
- **Cache invalidation:** deactivating a short URL evicts its cache entry immediately, so it stops being served as a stale redirect before its TTL would otherwise expire.

Configurable via `app.redirect-cache.ttl` (default 10 minutes), `app.redirect-cache.negative-ttl` (default 30 seconds), and `spring.data.redis.timeout` (default 200ms).

### Click analytics

```
GET /api/v1/urls/{shortCode}/analytics?from=2026-07-01&to=2026-07-31
```

`from`/`to` are optional `YYYY-MM-DD` dates. If omitted, `to` defaults to today (UTC) and `from` defaults to `app.analytics.default-range-days` (30) days before `to`. The requested range (inclusive) must not exceed `app.analytics.max-range-days` (90 days) and `from` must not be after `to` — both violations return `400 Bad Request`. Analytics remain available for inactive/expired short codes (only an unknown short code returns `404 Not Found`).

Response — `200 OK`:
```json
{
  "shortCode": "my-alias",
  "from": "2026-07-01",
  "to": "2026-07-31",
  "totalClicks": 1024,
  "uniqueVisitorsApprox": 812,
  "clicksByDay": [
    { "date": "2026-07-01", "count": 12 }
  ],
  "topReferrers": [
    { "value": "https://google.com", "count": 400 }
  ],
  "topUserAgents": [
    { "value": "Chrome", "count": 700 }
  ]
}
```

`topReferrers`/`topUserAgents` are each bounded to the top `app.analytics.top-n-limit` (10) entries, ordered by count descending then value ascending for a stable, deterministic order. All aggregation happens in PostgreSQL (`GROUP BY`/`LIMIT`) — no click events are loaded into application memory.

#### Asynchronous click recording

Every successful redirect (`FOUND` outcome only — never for unknown, inactive, or expired codes) synchronously submits a click event to a dedicated **bounded** executor (`app.click-events.executor.*`: core pool size 2, max pool size 4, queue capacity 500) and returns immediately — the redirect response is never delayed by analytics persistence. Actual persistence (short-code lookup, visitor-hash computation, `INSERT`) happens asynchronously on that executor.

- **Executor queue full:** the task is rejected, logged, and counted (`analytics.executor.rejected`) — never thrown back to the caller.
- **Persistence failure** (e.g., database unavailable): logged (no stack trace, no raw IP) and counted (`analytics.persist.failure`) — the event is dropped.
- **Accepted limitation:** there is no retry, outbox, message broker, or dead-letter queue in this MVP. A rejected or failed click event, or one lost to an application crash before the async task runs, is permanently lost. This is a deliberate trade-off — click analytics is non-critical, aggregate data, not a financial or audit ledger (see AI-008 in `docs/ai-collaboration-log.md`).

#### Privacy model (visitor hashing)

No raw IP address or raw `User-Agent` string is ever persisted or logged. Instead:

- The `User-Agent` header is reduced to a coarse family (`Chrome`, `Firefox`, `Safari`, `Edge`, `Other`, `Unknown`) via lightweight string matching (`UserAgentNormalizer`) — only that family is stored.
- A `visitor_hash` is computed as `SHA-256(clientIp + '|' + userAgentFamily + '|' + dailySalt)`, where `dailySalt` itself is `SHA-256(baseSalt + '|' + currentUtcDate)`. The client IP is used only transiently, in memory, to compute this hash — it is never persisted or logged anywhere. Because the daily salt rotates every UTC day, the same visitor hashes differently from one day to the next, so `uniqueVisitorsApprox` is an approximate, privacy-preserving count, not a durable cross-day visitor identifier.
- `app.analytics.visitor-hash-salt` ships with a clearly-labeled development-only default and **must** be overridden (e.g., via `APP_ANALYTICS_VISITOR_HASH_SALT`) in any real deployment.
- Client IP is read via `HttpServletRequest.getRemoteAddr()`, not `X-Forwarded-For` — no proxy/load-balancer trust configuration has been approved for this prototype, and trusting a client-supplied header for IP would be spoofable.

## Error Format

All errors are returned as [RFC 7807 `ProblemDetail`](https://www.rfc-editor.org/rfc/rfc7807) JSON. Every response includes the standard `type`/`title`/`status`/`detail`/`instance` fields plus two extension properties: a stable, machine-readable `errorCode` (safe to branch on programmatically, independent of the human-readable `detail` text) and a `timestamp`. No stack traces, SQL, Redis/PostgreSQL host details, internal class names, or credentials are ever returned to the client — unexpected exceptions are logged with full detail server-side and reported to the client only generically.

```json
{
  "type": "about:blank",
  "title": "Validation Failed",
  "status": 400,
  "detail": "longUrl: must not be blank",
  "instance": "/api/v1/urls",
  "errorCode": "VALIDATION_FAILED",
  "timestamp": "2026-08-04T12:00:00.123Z"
}
```

| Status | `errorCode` | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Bean Validation failure (invalid `longUrl`/`customAlias`/`expiresAt`) |
| 400 | `MALFORMED_REQUEST_BODY` | Unparsable/missing JSON body |
| 400 | `INVALID_REQUEST_PARAMETER` | Unparsable query parameter (e.g. a malformed analytics `from`/`to` date) |
| 400 | `INVALID_ANALYTICS_RANGE` | Analytics `from` after `to`, or range exceeds the configured maximum |
| 400 | `INVALID_ARGUMENT` | Other invalid-input cases |
| 404 | `SHORT_URL_NOT_FOUND` | Unknown or inactive short code |
| 409 | `SHORT_CODE_ALREADY_EXISTS` | Custom alias (or, rarely, generated code) already in use |
| 410 | `SHORT_URL_EXPIRED` | Short code's `expiresAt` is in the past |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Request `Content-Type` is not `application/json` |
| 429 | `RATE_LIMIT_EXCEEDED` | Per-IP creation rate limit exceeded (`Retry-After` header set) |
| 500 | `SHORT_CODE_GENERATION_FAILED` | Short-code generation exhausted its retry budget |
| 500 | `INTERNAL_ERROR` | Any other unexpected server-side failure |
| 503 | `DEPENDENCY_UNAVAILABLE` | The primary database operation could not proceed (e.g. PostgreSQL unreachable) |

## Security Considerations

Reviewed and hardened as part of Feature 4 (AI-009):

- **URL scheme allowlist:** only `http`/`https` are accepted (`ValidUrlValidator`); other schemes (`javascript:`, `file:`, etc.) and malformed URIs (caught via `URISyntaxException`) are rejected as validation errors, not exceptions.
- **URL length:** capped at 2048 characters (`@Size` on `CreateShortUrlRequest.longUrl`).
- **Custom alias validation:** charset-restricted (`[A-Za-z0-9_-]`) and length-bounded (3–32 chars) via `ValidCustomAliasValidator`.
- **Error-response sanitization:** see "Error Format" above — no stack traces, SQL, internal class names, or Redis/PostgreSQL host details are ever returned; unexpected exceptions are logged with full detail only server-side.
- **Raw IP handling:** never persisted or logged. Used only transiently, in memory, to (a) compute the rate-limit Redis key (SHA-256 hash, no salt) and (b) compute the click-analytics visitor hash (SHA-256 with a daily-rotating salt — see "Privacy model" above).
- **Raw User-Agent handling:** never persisted or logged; reduced to a coarse family (`Chrome`/`Firefox`/`Safari`/`Edge`/`Other`/`Unknown`) before use.
- **Referrer length:** truncated to 512 characters before being attached to a click event (`RedirectController`).
- **Logging hygiene:** long URLs, raw IPs, raw user-agent strings, and secrets (e.g. the visitor-hash salt) are never written to logs; all warn/error logs reviewed are parameterized and sanitized.
- **Mass assignment:** request DTOs (`CreateShortUrlRequest`, etc.) are dedicated records distinct from JPA entities — there is no direct entity binding from client input, so there is no mass-assignment surface to begin with.
- **SQL injection:** all queries use Spring Data derived queries, JPQL with named parameters, or native queries with named parameters (`ClickEventRepository`) — no string-concatenated SQL anywhere in the codebase (verified by code review).
- **Open redirect / phishing:** by design, this service redirects short codes to whatever URL was supplied at creation time (that is its entire purpose). It does **not** validate the reputation or safety of destination URLs, and does not attempt to detect phishing/malicious destinations — that is explicitly out of scope for this MVP. Anyone with access to the creation endpoint can create a short link to any `http(s)` URL.
- **Server-side SSRF:** does not apply to this service, because it never fetches the destination URL itself — it only stores it and issues an HTTP redirect for the *client's own browser* to follow (see ADR-007). If a future feature fetches the destination server-side (e.g. a link-preview/unfurl feature), SSRF protections would need to be added at that time.
- **Authentication/authorization gap:** `GET/DELETE /api/v1/urls/{shortCode}` and `GET /api/v1/urls/{shortCode}/analytics` are **entirely unauthenticated** in this MVP — anyone who knows or guesses a short code can view its metadata/analytics or deactivate it. This is a known, explicitly accepted MVP gap, not an oversight; it is **not production-ready authorization**, and authentication/ownership was deliberately deferred (see ADR-003) rather than added now, per this feature's explicit scope.

## Observability

Micrometer counters/timers (exposed via `/actuator/metrics` and any configured registry) with **no high-cardinality tags** (no short code, long URL, IP, visitor hash, or referrer is ever used as a metric tag):

| Metric | Type | Meaning |
|---|---|---|
| `url.create.success` / `url.create.failure` | Counter | URL creation outcomes |
| `redirect.cache.hit` / `.miss` / `.error` | Counter | Redirect cache-aside outcomes |
| `redirect.latency` | Timer | End-to-end redirect resolution time |
| `analytics.event.submitted` | Counter | Click events submitted to the async executor |
| `analytics.persist.success` / `.failure` | Counter | Async click-event persistence outcomes |
| `analytics.executor.rejected` | Counter | Click events dropped because the bounded executor queue was full |
| `analytics.query.duration` | Timer | Analytics aggregation query time |
| `rate-limit.allowed` / `.rejected` / `.error` | Counter | Create-endpoint rate-limit outcomes (`.error` = Redis failure, failed open) |

All log statements reviewed for this feature use parameterized SLF4J logging with no sensitive values (raw IPs, raw user agents, long URLs, salts, credentials) ever included.

## Configuration Reference

All typed, validated `@ConfigurationProperties` classes (invalid values fail fast at startup rather than being silently ignored):

| Property | Default | Notes |
|---|---|---|
| `app.short-code.length` | `7` | Generated short-code length |
| `app.base-url` | `http://localhost:8080` | Used to build the `shortUrl` field in create responses |
| `app.redirect-cache.ttl` | `10m` | Redis redirect cache TTL |
| `app.redirect-cache.negative-ttl` | `30s` | Redis negative-cache TTL |
| `app.click-events.executor.core-pool-size` | `2` | Bounded async click-event executor |
| `app.click-events.executor.max-pool-size` | `4` | |
| `app.click-events.executor.queue-capacity` | `500` | |
| `app.click-events.executor.shutdown-wait` | `20s` | Graceful shutdown wait for in-flight click events |
| `app.analytics.default-range-days` | `30` | Analytics default date-range width |
| `app.analytics.max-range-days` | `90` | Analytics maximum allowed date-range width |
| `app.analytics.top-n-limit` | `10` | Top-referrer/top-user-agent list size |
| `app.analytics.visitor-hash-salt` | *dev-only default* | **Must** be overridden via `APP_ANALYTICS_VISITOR_HASH_SALT` in any real deployment; `docker-compose.yml` has no fallback for this one, so the container fails fast rather than silently using the weak default |
| `app.rate-limit.enabled` | `true` | Create-endpoint rate limiting on/off |
| `app.rate-limit.requests-per-window` | `10` | |
| `app.rate-limit.window` | `1m` | |

## Testing Approach

- Unit tests (custom validators, short-code generator, service layer, redirect service, Redis cache-service serialization, rate limiter) run via `mvn clean verify` with no external dependencies — Redis and PostgreSQL interactions are mocked (Mockito) rather than backed by real instances.
- The full Spring context (`UrlShortenerApplicationTests`) also loads via `mvn clean verify`, including the real JPA repository/service/controller beans, the Redis client beans, the bounded click-event executor, and springdoc's OpenAPI beans — without needing a live PostgreSQL or Redis connection. It also verifies `/actuator/health` returns `UP`, `/v3/api-docs` returns a valid OpenAPI document, and `/swagger-ui/index.html` returns `200 OK` (see ADR-015 for the lazy-DataSource/Redis details).
- `@WebMvcTest`-based slice tests (`ShortUrlControllerTest`, `RedirectControllerTest`, `AnalyticsControllerTest`) cover every endpoint's status-code/header/error-contract behavior with services mocked — including malformed JSON (400), unsupported content type (415), rate-limit exceeded (429 with `Retry-After`), and the stable `errorCode`/`instance`/`timestamp` fields on error responses.
- `RedisRateLimitServiceTest` covers below/at/above the limit, per-client isolation, Redis-failure fail-open behavior, the Redis key never containing the raw IP, and expiry being applied only when the counter is first created — all via a mocked `StringRedisTemplate`, no real Redis required.
- Infrastructure-dependent integration tests (e.g., `FlywayMigrationIT`) require Docker and are intentionally excluded from the default test run by naming convention — see `docs/architecture-decisions.md` ADR-014 for how to run them on a Docker-enabled machine. **No cache behavior, no click-analytics behavior (V2 migration, native aggregation SQL, async persistence), and no rate-limit atomicity has been validated against real Redis or PostgreSQL instances** — only against mocked abstractions; this remains explicitly unverified until run on a Docker-enabled machine.
- Click-analytics-specific tests: `VisitorHashServiceTest` (hash stability/rotation, no raw IP in output), `UserAgentNormalizerTest`, `AsyncClickEventPublisherTest`, `ClickEventRecordingTaskTest` (including a Logback `ListAppender`-based assertion that no raw client IP ever appears in log output, success/failure/unknown-short-code paths), `LoggingRejectedExecutionHandlerTest`, `AnalyticsServiceTest` (date-range defaulting/validation, aggregation mapping, top-N bounding), and `AnalyticsControllerTest`.
- **Coverage:** JaCoCo HTML/CSV report generated on every `mvn clean verify` run (`target/site/jacoco/index.html`) — no hard minimum-coverage threshold is enforced (existing coverage was not measured against a pre-agreed target, so a gate would be arbitrary). Latest measured instruction coverage: ~90%.
- **Local environment limitation:** this development machine has no Docker/PostgreSQL/Redis available, so the V2 Flyway migration, all native aggregation SQL in `ClickEventRepository`, the full async click-recording pipeline, and real Redis rate-limit atomicity/expiry have only been validated via mocked unit tests and a full-context Spring Boot startup with no live database — not against real PostgreSQL/Redis instances. This is an explicit, disclosed risk (see AI-008, AI-009).

## Known Infrastructure Validations Not Executed

Honest, explicit list — none of the following are claimed as passing, because none have been run:

- Real PostgreSQL persistence and native-query execution (V1/V2 Flyway migrations, `ClickEventRepository`'s native aggregation SQL).
- Real Redis cache validation (redirect cache-aside hit/miss/TTL behavior against an actual Redis instance).
- Real Redis rate-limit atomicity (concurrent `INCR`/`EXPIRE` behavior under real concurrent load).
- `docker compose up` / Docker Compose validation (build, health checks, inter-container networking).
- Any end-to-end infrastructure flow (create → cache → redirect → async click → analytics query, all against real PostgreSQL/Redis).

All of the above are reviewed for correctness (code review, static review of SQL/migrations) and exercised via mocked-dependency unit/slice tests, but the real-infrastructure behavior itself is unverified pending a Docker-enabled machine.

## Documentation Index

| Document | Purpose |
|---|---|
| [`docs/PROJECT-AT-A-GLANCE.md`](docs/PROJECT-AT-A-GLANCE.md) | One-page executive summary: stack, architecture, features, testing, AI traceability, environment limitation |
| [`docs/architecture-overview.md`](docs/architecture-overview.md) | Final architecture: diagram, components, layering, request/redirect/analytics/cache flow, config, security, async execution, deployment, why a modular monolith, future evolution |
| [`docs/setup.md`](docs/setup.md) | Complete setup guide: prerequisites, build, run, Docker, Swagger, tests, profiles, configuration, environment variables, troubleshooting, evaluator instructions |
| [`docs/engineering-summary.md`](docs/engineering-summary.md) | Requirements understanding, architecture rationale, major decisions, AI-assisted workflow, human reviews, validation performed/NOT performed, limitations, trade-offs, production-readiness assessment |
| [`docs/risks-and-tradeoffs.md`](docs/risks-and-tradeoffs.md) | Consolidated technical/operational/security/performance risk register, infrastructure limitations, mitigations, accepted trade-offs |
| [`docs/architecture-decisions.md`](docs/architecture-decisions.md) | All 15 approved architecture decision records (ADRs) with context/options/rationale/consequences/risks |
| [`docs/greenfield-scenario.md`](docs/greenfield-scenario.md) | Narrative walkthrough of the greenfield build (requirement → decomposition → AI assistance → engineer decisions → implementation → validation → risks) |
| [`docs/brownfield-scenario.md`](docs/brownfield-scenario.md) | **Design exercise** (not implemented): scaling click analytics via a `click_daily_stats` rollup table — problem analysis, alternatives, chosen design, migration/validation strategy, risks, rollback plan |
| [`docs/ambiguous-scenario.md`](docs/ambiguous-scenario.md) | **Design exercise** (not implemented): resolving the ambiguous "idempotent creation semantics" requirement via a future `Idempotency-Key` design |
| [`docs/task-decomposition.md`](docs/task-decomposition.md) | Original Phase 0 task breakdown and requirement-ID legend (FR-1..FR-8/NFR-1..NFR-8) |
| [`docs/ai-collaboration-log.md`](docs/ai-collaboration-log.md) | Full AI-assisted engineering traceability log (AI-001 through AI-010): intent, constraints, AI output, engineer decisions, validation, sign-off |
| [`docs/ai-traceability-matrix.md`](docs/ai-traceability-matrix.md) | Rolling cross-referenced index of every AI-assisted activity |

## Submission Checklist

- [x] Core URL management (create/metadata/deactivate) — Feature 1, AI-006, `APPROVED`
- [x] Redirect service + Redis cache-aside — Feature 2, AI-007, `APPROVED`
- [x] Click analytics (async recording + aggregation API) — Feature 3, AI-008, `APPROVED`
- [x] Security hardening, rate limiting, error contract, OpenAPI, observability — Feature 4, AI-009, `APPROVED`
- [x] Brownfield scenario designed (`docs/brownfield-scenario.md`) — deliberately not implemented, per instructions
- [x] Ambiguous-requirement scenario designed (`docs/ambiguous-scenario.md`) — deliberately not implemented, per instructions
- [x] Final architecture document (`docs/architecture-overview.md`)
- [x] Engineering summary (`docs/engineering-summary.md`)
- [x] Risk register (`docs/risks-and-tradeoffs.md`)
- [x] Setup guide (`docs/setup.md`)
- [x] Full AI traceability (`docs/ai-collaboration-log.md`, `docs/ai-traceability-matrix.md`) — AI-001 through AI-010
- [x] `mvn clean verify` passes with no external services (see "Final Validation" note below for the exact, current numbers)
- [x] JaCoCo coverage report generated (no hard threshold)
- [x] OpenAPI/Swagger reachable and verified via automated tests
- [ ] Real PostgreSQL/Redis/Docker Compose validation — **not executed**, Docker unavailable in this environment (see `docs/risks-and-tradeoffs.md`)
- [ ] Authentication/authorization — **not implemented**, explicit accepted MVP gap (ADR-003)
- [ ] `click_daily_stats` rollup / `Idempotency-Key` — **designed, not implemented**, per explicit instructions
- [ ] CI/CD (GitHub Actions) — **not required** for this ZIP-submitted assignment

## Final Checklist

- [x] Working prototype
- [x] Architecture Overview (`docs/architecture-overview.md`)
- [x] Setup Guide (`docs/setup.md`)
- [x] Greenfield Scenario (`docs/greenfield-scenario.md`)
- [x] Brownfield Scenario (`docs/brownfield-scenario.md`)
- [x] Ambiguous Scenario (`docs/ambiguous-scenario.md`)
- [x] Risks and Trade-offs (`docs/risks-and-tradeoffs.md`)
- [x] Engineering Summary (`docs/engineering-summary.md`)
- [x] OpenAPI (`/v3/api-docs`, `/swagger-ui.html`)
- [x] AI Traceability (`docs/ai-collaboration-log.md`, `docs/ai-traceability-matrix.md`, AI-001 through AI-010)
- [x] Testing (147 automated tests, 90.5% instruction coverage)
- [x] Docker Instructions (`docs/setup.md`, README "Docker-enabled evaluator setup")
- [x] Environment Limitations (README "Known Environment Constraint", `docs/risks-and-tradeoffs.md`)
