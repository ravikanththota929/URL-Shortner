# Architecture Overview

## High-Level Diagram

```mermaid
flowchart TB
    Client[Client / Browser]

    subgraph App[URL Shortener - Spring Boot 3.3.4 / Java 17]
        direction TB
        SUC[ShortUrlController]
        RC[RedirectController]
        AC[AnalyticsController]
        GEH[GlobalExceptionHandler]

        SUS[ShortUrlService]
        RS[RedirectService]
        AS[AnalyticsService]
        RLS[RedisRateLimitService]

        RCS[RedirectCacheService]
        CEP[AsyncClickEventPublisher]
        CERT[ClickEventRecordingTask]
        VHS[VisitorHashService]
        UAN[UserAgentNormalizer]

        SUR[(ShortUrlRepository)]
        CER[(ClickEventRepository)]
        Exec[[Bounded Async Executor]]
    end

    PG[(PostgreSQL\nsource of truth)]
    Redis[(Redis\nbest-effort cache +\nrate-limit counters)]

    Client -->|POST /api/v1/urls| SUC --> RLS -->|INCR/EXPIRE| Redis
    SUC --> SUS --> SUR --> PG
    SUS --> RCS

    Client -->|GET /r/-shortCode-| RC --> RS --> RCS -->|cache-aside| Redis
    RS --> SUR
    RS -->|on FOUND| CEP --> Exec --> CERT
    CERT --> VHS
    CERT --> CER --> PG
    RC --> UAN

    Client -->|GET /api/v1/urls/-shortCode-/analytics| AC --> AS --> CER

    SUC -.errors.-> GEH
    RC -.errors.-> GEH
    AC -.errors.-> GEH
```

## Components

| Package | Responsibility |
|---|---|
| `controller` | HTTP boundary: `ShortUrlController` (create/metadata/deactivate), `RedirectController` (public redirect + request-metadata extraction), `AnalyticsController` (read-only aggregation API) |
| `service` | Business logic: `ShortUrlService`, `RedirectService`, `AnalyticsService`, `ShortCodeGenerator`, `VisitorHashService`, `UserAgentNormalizer`, `AsyncClickEventPublisher`, `ClickEventRecordingTask` |
| `repository` | Spring Data JPA interfaces: `ShortUrlRepository`, `ClickEventRepository` (+ `repository.projection` for aggregation projections) |
| `domain` | JPA entities: `ShortUrl`, `ClickEvent` (append-only) |
| `dto` | Request/response records, decoupled from entities (no mass-assignment surface) |
| `validation` | Custom Bean Validation: `@ValidUrl`, `@ValidCustomAlias` |
| `exception` | Domain exceptions + `GlobalExceptionHandler` (stable `ProblemDetail` contract) |
| `cache` | `RedirectCacheService` interface + `RedisRedirectCacheService` (the only implementation, always Redis-backed) |
| `ratelimit` | `RateLimitService` interface + `RedisRateLimitService` (fixed-window Redis counter) |
| `config` | Typed `@ConfigurationProperties`, `AsyncConfig`, `OpenApiConfig`, `ClockConfig` |

## Layering

Strict top-down dependency direction: `controller → service → repository → domain`. Controllers never touch repositories directly; services never depend on Spring MVC types (`HttpServletRequest` is read at the controller boundary and passed down as plain data — `RedirectRequestMetadata`, `ClickEventContext` — not as a servlet type). DTOs are the only types that cross the controller boundary in either direction; entities never do. This is a deliberate, enforced boundary, not an accident of file placement.

## Request Flow (Create)

1. `POST /api/v1/urls` → `ShortUrlController` calls `RateLimitService.checkAndRecord(clientIp)` first (Redis `INCR`/`EXPIRE`, fails open).
2. `@Valid` triggers Bean Validation (`@ValidUrl`, `@ValidCustomAlias`, `@Size`, `@Future`) — a failure short-circuits to `GlobalExceptionHandler` before any service code runs.
3. `ShortUrlService.createShortUrl`: custom alias (existence check + `DataIntegrityViolationException` catch as the authoritative race-safe fallback) or generated code (bounded retry loop, same race-safe fallback).
4. Persist via `ShortUrlRepository` (PostgreSQL, Flyway-managed schema); evict any stale cache entry (most importantly a prior negative-cache marker) via `RedirectCacheService`.
5. Micrometer counters (`url.create.success`/`.failure`) recorded; response mapped to `CreateShortUrlResponse`.

## Redirect Flow

1. `GET /r/{shortCode}` → `RedirectController` extracts request metadata (Referer trimmed to 512 chars, User-Agent normalized via `UserAgentNormalizer`, client IP via `getRemoteAddr()` — never `X-Forwarded-For`).
2. `RedirectService.getRedirect`: try Redis cache (`RedirectCacheService.find`) first.
   - **Cache hit (positive):** evaluate active/expiry from cached data.
   - **Cache hit (negative):** short-circuit to `404`, no PostgreSQL query.
   - **Cache miss:** query `ShortUrlRepository` (PostgreSQL); populate cache (TTL bounded by the URL's own `expiresAt`) or write a negative-cache entry if unknown.
   - **Redis failure at any point:** caught, logged, counted (`redirect.cache.error`), falls back to PostgreSQL — Redis is never authoritative.
3. On outcome `FOUND` only: `AsyncClickEventPublisher.publishClick` (synchronous, fast — increments a counter, hands off) → `ClickEventRecordingTask.recordAsync` on the bounded executor (out of the request's critical path).
4. Controller maps the outcome to `302`+`Location` / `404` / `410` — the target URL is never returned in a JSON body.

## Analytics Flow

1. `GET /api/v1/urls/{shortCode}/analytics?from=&to=` → `AnalyticsController` → `AnalyticsService`.
2. Verify the short code exists (404 if not) — analytics remain available for inactive/expired codes.
3. Default/validate the date range (`app.analytics.default-range-days`/`max-range-days`; `400` via `InvalidAnalyticsRangeException` on violation).
4. Run bounded aggregation queries against `ClickEventRepository` (`COUNT`, `COUNT DISTINCT visitor_hash`, `GROUP BY day`, top-N `GROUP BY referrer`/`user_agent_family` with `LIMIT` + stable tiebreak ordering) — all computed in PostgreSQL, never in application memory.
5. Map projections to `AnalyticsResponse`/`DailyCountEntry`/`NamedCountEntry`.

## Cache Flow

Cache-aside, Redis as a strictly best-effort accelerator, PostgreSQL always authoritative:

```mermaid
sequenceDiagram
    participant C as Client
    participant RS as RedirectService
    participant R as Redis
    participant PG as PostgreSQL

    C->>RS: GET /r/{shortCode}
    RS->>R: find(shortCode)
    alt cache hit
        R-->>RS: cached entry (positive or negative)
    else cache miss or Redis error
        RS->>PG: findByShortCode(shortCode)
        PG-->>RS: entity or empty
        RS->>R: cacheRedirect(...) / cacheNegative(...) (best-effort)
    end
    RS-->>C: 302 / 404 / 410
```

Cache invalidation is explicit and immediate on write: `ShortUrlService` evicts the cache entry after both `createShortUrl` (kills any stale negative-cache shadow) and `deactivate` (stops serving a now-inactive URL before its TTL would otherwise expire). A small, explicitly accepted race window exists between the PostgreSQL commit and the cache evict (ADR-011) — bounded by TTL, not eliminated by locking, since deactivation is rare and the impact is small and time-bounded.

## Configuration

All tunables are typed, `@Validated` `@ConfigurationProperties` classes (fail fast at startup on invalid values, not silently ignored) — see README "Configuration Reference" for the full table. Configuration is environment-driven (plain Spring Boot relaxed-binding environment variables in `docker-compose.yml`), not Spring profile-driven — deliberately, to keep the override mechanism uniform and explicit (`SPRING_DATASOURCE_URL`, `MANAGEMENT_HEALTH_DB_ENABLED`, `APP_ANALYTICS_VISITOR_HASH_SALT`, etc.) rather than introducing profile-activation as a second, parallel configuration axis.

## Security

See README "Security Considerations" for the full list. Summary: `http`/`https`-only scheme allowlist with malformed-URI rejection, bounded URL/alias length and charset validation, no raw IP/User-Agent/secret ever logged or persisted, no mass-assignment surface (dedicated DTOs), no string-concatenated SQL, sanitized `ProblemDetail` error responses (no stack traces/internal details), per-IP creation rate limiting (fail-open), and an explicitly accepted, documented gap: no authentication/authorization on any endpoint in this MVP.

## Async Execution

A single dedicated, bounded `ThreadPoolTaskExecutor` (`AsyncConfig`, `app.click-events.executor.*`: core 2 / max 4 / queue 500) handles click-event persistence only — deliberately not Spring's default unbounded `SimpleAsyncTaskExecutor`. A custom `RejectedExecutionHandler` (log + counter, never throws) and `AsyncUncaughtExceptionHandler` (log + counter, since `@Async void` methods otherwise silently swallow exceptions) make executor-queue-full and persistence-failure both visible and non-fatal. No retry/outbox/dead-letter queue exists — click-event loss under a full queue, a persistence failure, or an application crash before the async task runs is an explicitly accepted trade-off (ADR-010), since analytics is non-critical, aggregate data.

## Deployment

`Dockerfile` (multi-stage: `maven:3.9.9-eclipse-temurin-17` build → `eclipse-temurin:17-jre-alpine` runtime, non-root user, `curl`-based `HEALTHCHECK`) and `docker-compose.yml` (`postgres:16.4-alpine`, `redis:7.4-alpine`, health-check-gated startup ordering) are written and reviewed but **not executed** in the environment this project was built in (no Docker available) — see `docs/setup.md` for exact evaluator instructions on a Docker-enabled machine.

## Technology Stack

Java 17, Spring Boot 3.3.4, Maven; PostgreSQL (Spring Data JPA + Flyway); Redis (Lettuce); springdoc-openapi 2.6.0; Micrometer/Actuator; JUnit 5/Mockito/AssertJ/Testcontainers (test-scope)/JaCoCo; Docker/Docker Compose. Full rationale for every version/library choice is in `docs/architecture-decisions.md`.

## Why a Modular Monolith Was Chosen

- **Scope-appropriate:** a URL shortener's core domain (create/redirect/analytics) is small and highly cohesive — splitting it into separate deployable services would add network calls, distributed-transaction/consistency concerns, and operational overhead (multiple deployments, service discovery, inter-service auth) with no corresponding benefit at this scale.
- **Single source of truth is simpler to reason about:** PostgreSQL as the one authoritative store, with Redis strictly as an accelerator, is a coherent consistency model that a microservices split would complicate (which service owns the cache? how do services agree on cache invalidation timing?).
- **Faster iteration for a 2–3 day assignment:** a modular monolith with clean package boundaries (`controller`/`service`/`repository`/`domain`, one-directional dependencies) captures most of the *maintainability* benefit people seek from microservices (clear ownership, testable units, replaceable implementations behind interfaces like `RedirectCacheService`/`ClickEventPublisher`/`RateLimitService`) without the *operational* cost.
- **Genuine extraction points already exist if scale later demands it:** the click-analytics write/read path is already decoupled behind `ClickEventPublisher`/`AnalyticsService` interfaces and its own bounded executor — a natural seam to extract into a separate service later, without a full rewrite, if analytics load ever justifies it (see `docs/brownfield-scenario.md` for the first step down that path — a rollup table — before reaching for a separate service or a different data store like ClickHouse).

## Future Evolution

- Click-analytics rollup table (`click_daily_stats`) if raw-table aggregation becomes a bottleneck — fully designed in `docs/brownfield-scenario.md`, not yet built.
- `Idempotency-Key` support on URL creation — fully designed in `docs/ambiguous-scenario.md`, not yet built.
- Authentication/ownership model for management endpoints (metadata/deactivate/analytics), currently unauthenticated by explicit MVP decision (ADR-003).
- Extraction of the click-analytics subsystem into a separately deployable/scalable component, if load ever outgrows what a rollup table alone can address — evaluate ClickHouse or a similar OLAP store at that point (see `docs/brownfield-scenario.md` §6).
- CI/CD (GitHub Actions or equivalent) — explicitly out of scope for this assignment (ZIP submission, no GitHub Actions required) but a natural next step for any real deployment.
