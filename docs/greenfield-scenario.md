# Greenfield Scenario — URL Shortener

This document is the narrative "before/after" record of the greenfield build described by this repository: a new URL Shortener service built from a one-line prompt through requirements analysis, critical review, and four implemented features (a fifth, documentation-only phase then produced the final engineering package — see `docs/engineering-summary.md`). It complements — and does not duplicate — the granular AI-by-AI traceability in `docs/ai-collaboration-log.md`; this document tells the story, that one carries the receipts.

## 1. Initial Requirement

The starting brief was intentionally broad and under-specified, in the style of a real product ask: build a production-quality URL Shortener with URL creation (optionally with a custom alias and expiration), a redirect endpoint, click analytics with privacy-safe visitor identification, and abuse prevention — all with an AI-assisted engineering workflow in which the engineer, not the AI, owns architecture, correctness, security, and production-readiness decisions.

Several requirements were deliberately left ambiguous by the brief to create genuine engineering decision points: the exact redirect HTTP status code, short-code generation strategy, visitor-privacy mechanism, cache-consistency trade-offs, rate-limiting scope, and the split between MVP scope and demonstration scenarios (greenfield/brownfield/ambiguous-requirement).

## 2. Decomposition

The work was decomposed in two passes before any code was written:

1. **Requirements analysis (AI-001):** normalized the brief into FR-1..FR-8/NFR-1..NFR-8, produced an initial API design, domain model, architecture, and a task breakdown.
2. **Critical architecture review (AI-002):** the engineer explicitly asked for the proposal to be *challenged*, not rubber-stamped. This pass rejected several over-engineered ideas (a circuit-breaker library for a single Redis dependency, general Idempotency-Key support in the MVP, optimistic locking with no concurrent-writer scenario to justify it, full OpenTelemetry tracing) and tightened the real risks (uniqueness must be enforced by a DB constraint plus catch, not a check-then-insert race; cache invalidation needed on both create and deactivate to avoid a negative-cache-shadow bug). The resulting 16 approved decisions became the ADRs in `docs/architecture-decisions.md`.

Implementation then proceeded as four feature-sized vertical slices rather than dozens of micro-tasks (after an initial, more granular Phase 0 task-based start — see `docs/task-decomposition.md`):

| Feature | Scope |
|---|---|
| 1 — Core URL Management | Create/metadata/deactivate, validation, Flyway baseline |
| 2 — Redirect Service and Redis Cache | Public redirect, cache-aside, negative caching, graceful Redis degradation |
| 3 — Click Analytics | Async click recording, visitor-hash privacy model, bounded aggregation API |
| 4 — Security, API Quality and MVP Hardening | Rate limiting, error-contract consistency, OpenAPI docs, comprehensive controller tests, observability, security review |

## 3. AI Assistance

For every feature, GitHub Copilot was asked to design and implement a complete vertical slice in one pass (entities/repositories/DTOs/validators/services/controllers/exception mapping/tests/config/docs), rather than being driven task-by-task through individual files. The engineer's role at each step was to:

- Set explicit, written constraints and exclusions *before* implementation (what NOT to build, e.g. "do not implement rate limiting yet" during Feature 3).
- Review the AI's output for correctness, security, and architectural fit — not simply accept it.
- Require honest, unfabricated validation reporting: every AI log entry distinguishes what was actually run (`mvn clean verify`, specific test counts) from what was deliberately **not executed** (real PostgreSQL/Redis/Docker validation), never blurring the two.
- Require a single AI traceability log entry and a single implementation commit per feature, keeping the audit trail proportional to the size of the decision rather than noisy.

## 4. Engineer Decisions

Representative decisions the engineer made or explicitly approved, beyond accepting the AI's first draft:

- Downgraded the target Java version from 21 to 17 (ADR-013) to match the only JDK actually available in this environment, after the AI's first attempt exposed the mismatch as a build failure — a deliberate, documented engineering trade-off, not an accident.
- Approved the "lazy DataSource" pattern (ADR-015) as genuine engineering (a known pattern for decoupling application startup from external dependency availability), not a hack, after confirming it empirically via a real `mvn clean verify` run.
- Rejected a circuit-breaker library for Redis in favor of a bounded timeout + try/catch fallback (ADR-009) — simpler, sufficient for a single non-critical dependency on one read path.
- Approved random Base62 short codes over sequential IDs specifically to avoid enumeration (ADR-002), and a daily-rotating salted hash for visitor identification over raw IP storage or a stable long-term hash (ADR-006).
- Scoped rate limiting to the creation endpoint only, using a plain Redis `INCR`/`EXPIRE` counter rather than a dedicated library (ADR-008), and required it to fail open rather than risk blocking legitimate URL creation during a Redis outage.
- Required every AI log entry to explicitly separate "what was locally validated" from "what infrastructure validation was NOT executed" — and caught and corrected an incident where an unrelated autonomous background agent silently altered `pom.xml`, a test file, and two documentation files, reverting all of it and recording the incident transparently (AI-003) rather than treating it as if it never happened.

## 5. Implementation

The final codebase (see `README.md` for the full architecture summary and API reference) is a layered Spring Boot 3.3.4 / Java 17 modular monolith: `controller` → `service` → `repository` → `domain`, with `dto`/`validation`/`exception`/`config`/`cache`/`ratelimit` as supporting packages. PostgreSQL (via Spring Data JPA, schema-versioned with Flyway) is the single source of truth; Redis (via Lettuce/`StringRedisTemplate`) is used only as a best-effort cache-aside accelerator for redirects and as the backing store for the per-IP creation rate limiter — both fail gracefully to PostgreSQL-only behavior (redirect) or fail open (rate limiting) if Redis is unavailable. Click analytics are recorded asynchronously via a dedicated bounded executor so they never add latency to the redirect response, and are exposed through a read-only, `LIMIT`/`GROUP BY`-bounded aggregation API. Every error response follows a single, stable `ProblemDetail`-based contract (RFC 7807 plus `errorCode`/`instance`/`timestamp` extension fields).

## 6. Validation

At every feature boundary, `mvn clean verify` was run and its actual result — test count, failures, errors — was reported, never assumed or fabricated. As of Feature 4 closure: 147 tests, 0 failures, 0 errors, `BUILD SUCCESS`, with a JaCoCo coverage report generated (no hard threshold enforced). The full Spring application context (including real JPA/Flyway/Redis/async-executor/OpenAPI beans) was confirmed to start with no live PostgreSQL, Redis, or Docker — and `/actuator/health`, `/v3/api-docs`, and `/swagger-ui/index.html` were all confirmed reachable via automated tests. What was **not** executed, and is never claimed as passing, is explicitly listed in `README.md`'s "Known Infrastructure Validations Not Executed" section: real PostgreSQL persistence/native-query behavior, real Redis cache/rate-limit behavior, and Docker Compose itself.

## 7. Risks

- **Unvalidated infrastructure surface:** the single largest residual risk is that no code path touching real PostgreSQL, real Redis, or Docker Compose has been executed against actual infrastructure — only reviewed statically and exercised against mocks. This is disclosed consistently (README, every relevant AI log entry) rather than hidden, but it remains a real risk until run on a Docker-enabled machine.
- **Accepted click-event loss:** by design, there is no retry/outbox/dead-letter mechanism for asynchronous click recording (ADR-010) — a rejected, failed, or crash-interrupted click event is permanently lost. Acceptable for non-critical aggregate analytics, not for a financial or audit ledger.
- **No authentication/authorization:** metadata, deactivation, and analytics endpoints are entirely unauthenticated in this MVP (ADR-003) — anyone who knows or guesses a short code can view or deactivate it. Explicitly deferred, not an oversight.
- **Open redirect by design:** the service will redirect to any `http(s)` URL supplied at creation time, with no destination-reputation checking. This is inherent to what a URL shortener does, not a bug, but it is a real abuse surface worth flagging to any evaluator.
- **Fixed-window rate limiting:** a Redis `INCR`/`EXPIRE` fixed window (rather than a sliding window) allows some burst traffic clustered around a window boundary; considered acceptable for this MVP's abuse-prevention goals.
