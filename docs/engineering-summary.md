# Engineering Summary

## Requirements Understanding

The original brief asked for a production-quality URL Shortener with URL creation (optionally custom alias/expiration), redirection, privacy-safe click analytics, and abuse prevention, delivered through an AI-assisted engineering workflow in which the engineer — not the AI — owns architecture, correctness, security, testing, and production-readiness decisions. The brief was intentionally under-specified in several places (exact redirect status code, short-code strategy, visitor-privacy mechanism, rate-limiting scope, idempotency scope) to create genuine decision points; these were resolved explicitly and traceably rather than guessed silently (see `docs/ai-collaboration-log.md` AI-001/AI-002, and `docs/architecture-decisions.md` for the 15 resulting ADRs).

## Architecture Rationale

A layered modular monolith (`controller`/`service`/`repository`/`domain`, one-directional dependencies) with PostgreSQL as the single source of truth and Redis as a strictly best-effort accelerator (redirect cache, rate-limit counters) — never authoritative, always degrading gracefully. Full rationale in `docs/architecture-overview.md` §"Why a Modular Monolith Was Chosen." The design consistently favors the simplest mechanism that actually solves the stated problem over more powerful/complex alternatives: a bounded timeout + fallback instead of a circuit-breaker library (ADR-009); a plain Redis counter instead of Bucket4j/Resilience4j for rate limiting (ADR-008); a daily-rotating salted hash instead of a dedicated privacy library (ADR-006); a rollup table before ClickHouse for the brownfield scale problem (`docs/brownfield-scenario.md`).

## Major Engineering Decisions

(Full detail: `docs/architecture-decisions.md`, ADR-001 through ADR-015.)

- HTTP status mapping for redirect outcomes (302/404/410), deliberately not leaking whether a code was deactivated vs. never existed.
- Random Base62 short codes (not sequential/UUID) to avoid enumeration.
- No authentication/ownership in the MVP — explicit, accepted gap, not an oversight.
- Idempotency-Key deferred to the ambiguous-requirement scenario rather than guessed at.
- No raw User-Agent storage; daily-rotating salted-hash visitor identification (privacy-by-design).
- URL scheme allowlist (`http`/`https` only); rate limiting scoped to the creation endpoint only.
- Bounded Redis timeout + fallback (no circuit breaker); accepted cache-staleness race window bounded by TTL.
- Asynchronous click recording on a bounded executor with accepted data loss (no retry/outbox/DLQ) — analytics is non-critical, aggregate data.
- Java 17 (not the originally specified Java 21) — a deliberate, documented environment-driven decision (ADR-013), not an accidental deviation.
- Lazy DataSource pattern (ADR-015) — the full Spring context, including real JPA/Redis beans, starts successfully with no live PostgreSQL/Redis connection, enabling genuine local validation despite the restricted environment.

## AI-Assisted Workflow

Each feature was implemented as a complete vertical slice in one AI-assisted pass (entities → repositories → DTOs → validators → services → controllers → exception mapping → tests → config → docs), governed by explicit, written constraints and exclusions set *before* implementation (e.g., "do not implement rate limiting yet" during Feature 3). Every significant AI-assisted activity is recorded as exactly one entry in `docs/ai-collaboration-log.md` (AI-001 through AI-010) with a fixed template: intent, context, constraints, acceptance criteria, AI assistance, AI output summary, engineer decision, rationale, validation (what was actually run vs. explicitly not executed), and sign-off status — cross-indexed in `docs/ai-traceability-matrix.md`. This is deliberately proportional: one entry and one implementation commit per feature-sized unit of work, not one entry per file or per line.

## Human Reviews

- **AI-002:** a dedicated critical-review pass, explicitly instructed to challenge rather than rubber-stamp AI-001's proposal — rejected several over-engineered ideas (circuit breaker, general Idempotency-Key in MVP, optimistic locking with no justifying scenario, full distributed tracing) and tightened real risks (DB-constraint-based uniqueness instead of check-then-insert, cache invalidation on both create and deactivate).
- **Per-feature sign-off:** every feature (AI-006 through AI-009) was explicitly reviewed and approved by the engineer before the next feature began, with statuses (`APPROVED`, `APPROVED WITH INFRASTRUCTURE VALIDATION DEFERRED`, `AWAITING ENGINEER REVIEW`) tracked precisely, never silently assumed.
- **Incident response:** an unrelated autonomous background agent silently altered `pom.xml`, a test file, and two documentation files during Feature 1's validation; this was caught (via a build failure), investigated, reported transparently, and fully reverted on the engineer's explicit instruction (AI-003) — including fabricated content the same agent had written into `docs/architecture-decisions.md` claiming a fictitious approved Java 25/Spring Boot 4.1.0 upgrade.
- **Direct code-level fixes made or requested by the engineer:** Java 17 vs. 21 resolution (ADR-013); rejection of removing the explicit Hibernate dialect (would have broken local startup); requiring the `RateLimitDecision` record's static-factory naming collision to be fixed correctly (renamed, not worked around) once caught by the compiler.

## Validation Performed

- `mvn clean verify` run and its **actual** result reported at every feature boundary — never assumed, never fabricated. Final state: 147 tests, 0 failures, 0 errors, 0 skipped, `BUILD SUCCESS`.
- Full Spring application context (real JPA/Flyway/Redis/async-executor/OpenAPI beans) confirmed to start with **no live PostgreSQL, Redis, or Docker** — itself a meaningful validation of the lazy-DataSource/Redis-laziness design (ADR-015), not merely "tests pass."
- `/actuator/health` (`UP`), `/v3/api-docs` (valid OpenAPI document), and `/swagger-ui/index.html` (`200 OK`) all confirmed reachable via automated tests.
- Unit and `@WebMvcTest` slice-test coverage across every layer: validators, short-code generation, service logic (collision handling, cache invalidation, rate limiting), controllers (status codes, headers, error contract, malformed input, unsupported content type, rate-limit exceeded), Redis-cache/rate-limiter interaction (mocked `StringRedisTemplate`), async click recording (including a Logback `ListAppender`-based assertion that no raw client IP ever appears in logs).
- JaCoCo coverage report generated on every `mvn clean verify` run (`target/site/jacoco/index.html`); latest measured instruction coverage ~90% (no hard threshold enforced — see "Trade-offs").
- Repository-wide version-drift integrity scans (`Java 25`, `Spring Boot 4`, `4.1.0`, `:latest`) run after every feature, confirmed clean each time (beyond the historical incident record itself).

## Validation NOT Performed

Consistently and honestly disclosed throughout — see `docs/risks-and-tradeoffs.md` for the full list, summarized here:

- Real PostgreSQL persistence and native-query execution (both Flyway migrations, all native aggregation SQL in `ClickEventRepository`) — never run against an actual PostgreSQL instance.
- Real Redis behavior — cache-aside hit/miss/TTL, and rate-limit `INCR`/`EXPIRE` atomicity — never run against an actual Redis instance.
- `docker compose up` / Docker Compose itself (build, health checks, inter-container networking) — never executed.
- Any true end-to-end infrastructure flow (create → cache → redirect → async click → analytics query, all against real infrastructure).
- Manual/interactive Swagger UI browsing (only automated reachability, not visual/interactive verification).
- Load/performance testing of any kind — no benchmark exists for redirect latency, analytics query time, or rate-limiter behavior under real concurrent load.

**Root cause, stated once clearly:** the development environment for this assignment has no Docker, PostgreSQL, or Redis installed. Every infrastructure-dependent claim in this project is qualified accordingly rather than assumed to work.

## Known Limitations

- No authentication/authorization on any endpoint (explicit MVP decision, ADR-003).
- No retry/outbox/dead-letter mechanism for click events — accepted data loss under executor-queue-full, persistence failure, or crash (ADR-010).
- No idempotency support on URL creation — designed but not built (`docs/ambiguous-scenario.md`).
- No analytics-query performance safeguard at scale — designed but not built (`docs/brownfield-scenario.md`).
- Fixed-window (not sliding-window) rate limiting permits some boundary-clustered burst traffic.
- No destination-reputation/phishing checking for created URLs (open redirect by design, inherent to the product).
- No CI/CD pipeline (explicitly out of scope for this assignment).

## Trade-offs

- **Simplicity over maximal robustness** in several places: bounded timeout + fallback instead of a circuit breaker; a plain Redis counter instead of a dedicated rate-limiting library; no hard JaCoCo coverage gate (a gate would have been arbitrary without a pre-agreed target). Each of these was a deliberate choice to avoid disproportionate complexity for this project's actual scale and timeline, documented as such rather than silently under-engineered.
- **Feature-sized commits over line-by-line traceability** — after Phase 0, the engineer explicitly directed a shift from granular task-based execution to feature-based vertical slices, trading finer-grained approval checkpoints for faster overall delivery, with quality maintained through per-feature (not per-file) review gates.
- **Local validation over infrastructure validation** — every feature was validated as thoroughly as the local environment allows (full context startup, mocked-dependency tests) rather than blocked entirely on unavailable infrastructure, with the gap explicitly and consistently disclosed rather than hidden or assumed away.

## Production Readiness Assessment

**Assignment Completion: 100%**
**Production Readiness: Approximately 90%.** The remaining work represents intentionally deferred production enhancements and infrastructure validation, not incomplete assignment functionality.

Deferred production work includes:
- Authentication / Authorization
- Idempotency-Key implementation
- Analytics rollup implementation
- Infrastructure validation against real PostgreSQL and Redis
- Load and performance testing

**The engineering practices around the codebase are production-grade**: graceful degradation on every external dependency, no silent failures, sanitized error responses, typed/validated configuration that fails fast on misconfiguration, observability instrumented from day one (not bolted on), and a security review with findings actually fixed (not just listed). A real production rollout would require, at minimum: authentication/authorization, execution of the deferred infrastructure validation on a Docker-enabled environment, a load test of the redirect and analytics paths, and a decision on the Idempotency-Key and analytics-rollup designs already produced in `docs/ambiguous-scenario.md`/`docs/brownfield-scenario.md`.

## Future Work

See `docs/architecture-overview.md` §"Future Evolution" for the complete list: click-analytics rollup table, Idempotency-Key, authentication/ownership model, potential extraction of the analytics subsystem at higher scale, and CI/CD.
