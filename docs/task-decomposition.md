# Task Decomposition & Requirement Traceability

Maps Requirement → Task → Acceptance Criteria → Dependencies for the approved MVP plan (post architecture review). This is the initial version created during preparation (Phase "P0"); it will be kept current as implementation proceeds.

## Requirement ID Legend

### Functional Requirements
| ID | Requirement |
|---|---|
| FR-1 | URL creation: validate input, generate a unique short code, support optional custom alias and optional expiration |
| FR-2 | Redirection: `GET /r/{shortCode}` distinguishes valid (302), expired (410), and unknown/inactive (404) |
| FR-3 | Redirect reads use Redis cache-aside with PostgreSQL as source of truth, with graceful fallback on Redis failure |
| FR-4 | Click event capture: timestamp, referrer, parsed user-agent family, privacy-safe visitor hash — asynchronous, non-blocking |
| FR-5 | Analytics retrieval for a short URL (bounded date range, capped top-N breakdowns) |
| FR-6 | Metadata retrieval and idempotent deactivation of a short URL |
| FR-7 | *(Deferred to ambiguous-requirement scenario)* Idempotent creation via `Idempotency-Key` — not in MVP |
| FR-8 | Cache invalidation on state changes (deactivation and creation) |

### Non-Functional Requirements
| ID | Requirement |
|---|---|
| NFR-1 | Redirect path performance — cache hit path fast, DB fallback bounded |
| NFR-2 | Availability / graceful degradation on dependency failure |
| NFR-3 | Scalability — stateless, horizontally scalable application |
| NFR-4 | Security — input validation, scheme allowlisting, rate limiting, data minimization, no leaked internals |
| NFR-5 | Observability — health/readiness, metrics |
| NFR-6 | Data consistency — eventual consistency accepted for cache and analytics |
| NFR-7 | Testability — unit + integration coverage, including edge cases |
| NFR-8 | Maintainability — layered architecture, documented decisions |

---

## Preparation Tasks (P0) — Completed

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| All | P0.1 | Requirements analysis & engineering plan | Normalized FR/NFR, assumptions, ambiguities, API/domain/architecture/data model proposals, risks, phased plan, task breakdown produced | — |
| All | P0.2 | Critical architecture review | Over-engineering and correctness risks identified; final MVP scope, architecture, API contract, data model, task list, AI workflow, and scenario recommendations produced | P0.1 |
| NFR-8, process | P0.3 | Documentation & traceability scaffolding (this document set) | `docs/ai-collaboration-log.md`, `docs/ai-traceability-matrix.md`, `docs/architecture-decisions.md`, `docs/task-decomposition.md` created and internally consistent with approved decisions | P0.2 |

---

## Phase 0 — Project Scaffolding

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| NFR-8, NFR-3 | T0.1 | Maven skeleton (Java 17, Spring Boot 3.3.4) | `mvn verify` passes on empty skeleton; app starts and responds on `/actuator/health` | P0.3 |
| NFR-2, NFR-3 | T0.2 | Dockerfile (app) + Docker Compose (app + Postgres + Redis) | `docker compose up` runs the full stack end-to-end | T0.1 |
| FR-1, NFR-6 | T0.3 | Flyway baseline migration (`short_urls`) | Schema matches final data model after startup on a clean DB | T0.2 |
| NFR-7 | T0.4 | GitHub Actions: build + test job | **DEFERRED/OPTIONAL** — not required for ZIP submission (no GitHub repo required); will not be added solely to compensate for the local machine's inability to run Docker/Postgres/Redis (ADR-014). Only revisit if separately re-approved. | T0.1 |
| NFR-4 | T0.5 | Global `@ControllerAdvice` + sanitized error contract | All triggered exception types map to a `{error, message}` body with no stack traces/internal class names | T0.1 |
| FR-1, NFR-4 | T0.6 | Bean Validation on request DTOs | Invalid payloads rejected with 400 before reaching the service layer | T0.1 |
| NFR-7 | T0.7 | `Clock` bean abstraction | Expiration logic is unit-testable with a fixed/mock clock | T0.1 |

## Execution Model & Validation Policy (updated 2026-08-04, see ADR-014)

The assignment is submitted as a ZIP file; a GitHub repository and GitHub Actions are not mandatory and are **not** being introduced solely to compensate for the fact that this local development machine cannot run Docker, PostgreSQL, or Redis. Local git commits remain the traceability mechanism (commit hashes are additionally recorded in `docs/ai-collaboration-log.md`/`docs/ai-traceability-matrix.md` in case the `.git` directory is not included in the submitted ZIP).

From T0.3 onward, every task's validation is split into two explicit categories:

- **Local validation** (executed on this machine for every task): compilation (`mvn clean verify`), unit tests, Spring context-load tests, and any infrastructure-independent test (e.g., static review of SQL/config, mocked-dependency tests). Must pass locally before a task is reported as validated.
- **Infrastructure-dependent validation** (NOT executed on this machine): Testcontainers-based integration tests against real PostgreSQL/Redis, Flyway migrations run against a real PostgreSQL instance, Docker Compose build/up/health checks, and any end-to-end validation requiring the containerized stack. These are still written, statically reviewed, and clearly separated (by naming convention, e.g. `*IT.java` vs `*Test.java`) from local tests, but are explicitly reported as **NOT EXECUTED** — never fabricated as passing. Exact evaluator instructions for running them on a Docker-enabled machine are recorded in ADR-014 of `docs/architecture-decisions.md`.

## Phase 1 — Core Domain (Postgres only)

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| FR-1 | T1.1 | `ShortUrl` entity + repository | CRUD verified against real Postgres (Testcontainers) | T0.3 |
| FR-1, NFR-4 | T1.2 | Random Base62 generator + DB-constraint-violation retry | Correct alphabet/length; retries on simulated constraint violation; bounded retries with a clear failure mode | T1.1 |
| FR-1, NFR-4 | T1.3 | URL validation (scheme allowlist, length, syntax) | Valid http/https accepted; disallowed schemes, oversized, and malformed input rejected with 400 | T0.6 |
| FR-1, NFR-4 | T1.4 | Custom alias validation + DB-constraint-based uniqueness | Invalid charset/length → 400; duplicate alias → 409 via constraint-violation catch, not a pre-check | T1.1 |
| FR-1 | T1.5 | `POST /api/v1/urls` endpoint wiring | 201 with/without alias/expiration; 400/409 paths verified | T1.1–T1.4, T0.5, T0.6 |
| FR-2 | T1.6 | `GET /r/{shortCode}` redirect (Postgres only) | 302/404/410 returned per the approved status-code contract | T1.1 |
| FR-6 | T1.7 | `GET /api/v1/urls/{shortCode}` metadata | 200 including `active` flag (even after deactivation); 404 if never existed | T1.1 |
| FR-6 | T1.8 | `DELETE /api/v1/urls/{shortCode}` idempotent deactivate | 204 on first and all repeat calls; 404 only if never existed | T1.1 |

## Phase 2 — Redis Cache-Aside Layer

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| FR-3, NFR-2 | T2.1 | Redis client config with bounded command timeout | Timeout value enforced in client configuration | T1.6 |
| FR-3, NFR-1 | T2.2 | Cache-aside read/populate on redirect + negative caching | Miss → DB → cache populate verified; hit path verified; nonexistent codes negatively cached with short TTL | T2.1 |
| FR-3, NFR-2 | T2.3 | Redis failure fallback (timeout + try/catch, no circuit breaker) | Redirect still correct within acceptable latency when Redis is down/unreachable; no unhandled exception surfaces to the client | T2.2 |
| FR-8 | T2.4 | Cache invalidation on deactivate **and** on create | Deactivate → next redirect is not served stale from cache; create → any prior negative-cache entry for that code/alias is cleared immediately | T1.8, T1.5, T2.2 |
| NFR-2, NFR-5 | T2.5 | Health group configuration (Redis non-fatal to readiness) | Readiness stays UP with Redis down and Postgres up; general health still reports Redis DOWN | T2.3 |

## Phase 3 — Analytics

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| FR-4 | T3.1 | `ClickEvent` entity + repository + migration | Persistence and indexed query by `short_url_id`/date range verified | T0.3 |
| FR-4, NFR-4 | T3.2 | Visitor-hash generation (salted, daily-rotating) | Same IP+UA on the same day → same hash; different day → different hash; raw IP never appears in the generated object or logs | — |
| FR-4, NFR-1, NFR-2 | T3.3a | Bounded async executor + `AsyncUncaughtExceptionHandler` + graceful shutdown config | Rejected/failed async tasks are logged and a metric is incremented; shutdown waits a bounded time for in-flight tasks | T0.1 |
| FR-4, NFR-1 | T3.3b | Async click-event publish/listener wired into the redirect flow | Redirect latency/response is unaffected even when click persistence is slow or fails (verified with injected delay/failure) | T1.6, T3.1, T3.2, T3.3a |
| FR-5 | T3.4 | Analytics service + `GET .../analytics` (bounded range/top-N) | Correct aggregation; default 30-day range applied when unspecified; top-N lists capped | T3.1 |

## Phase 4 — Security Hardening

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| NFR-4 | T4.1 | Create-endpoint rate limiting (Redis `INCR`/`EXPIRE`) | Requests over the configured threshold from the same IP return 429; under-threshold requests succeed | T1.5 |
| NFR-4 | T4.2 | Error-response sanitization audit across all controllers | No stack traces or internal class names in any error path, including unexpected 500s | T0.5 |

## Phase 5–6 — Reliability & Test Hardening

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| NFR-7 | T6.1 | Full unit test suite for validators/generators/services | Edge cases covered: empty/huge URL, unicode alias, alias/code collision race, expiry boundary | ongoing |
| NFR-7 | T6.2 | Full integration test suite (Testcontainers Postgres + Redis) | End-to-end create → redirect → analytics flow passes in CI | T2.x, T3.x |
| NFR-7 | T6.3 | API contract/validation tests | Bad payloads, wrong content types, and missing fields match the documented error contract | T1.5 |

## Phase 7 — Observability & Documentation

| Requirement | Task ID | Task | Acceptance Criteria | Dependencies |
|---|---|---|---|---|
| NFR-8 | T7.1 | OpenAPI annotations | Swagger UI accurately reflects request/response schemas and status codes for all endpoints | all endpoints |
| NFR-5 | T7.2 | Micrometer custom counters (cache hit/miss, async failure) | Metrics visible at `/actuator/metrics` | T2.x, T3.3a |
| NFR-8 | T8.1 | README (setup/run/API summary) | A new engineer can run the app and call the API following only the README | all |
| NFR-8 | T8.2 | Architecture/decisions documentation finalized | Captures final decisions for every ambiguity with rationale (this document set) | all |
| process | T8.3 | AI-assistance traceability log maintained | Entries present only for significant/ambiguous decisions, per the AI-assisted engineering workflow | ongoing |

---

## Notes
- Task IDs and dependencies match the final task list approved in the architecture review (AI-002). No new tasks have been added or removed since that approval.
- FR-7 (idempotent creation) is intentionally not mapped to an MVP task — it is tracked separately as the project's ambiguous-requirement scenario and will get its own task ID(s) when that scenario is executed.
- The brownfield scenario (click-analytics rollup, ADR-012) is intentionally not yet broken into tasks — it will be decomposed at the point it is introduced, after the MVP analytics endpoint (T3.4) exists and can be benchmarked.
