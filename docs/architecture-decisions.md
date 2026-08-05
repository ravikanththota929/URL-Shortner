# Architecture Decision Records

Records the engineering decisions approved by the engineer following the critical architecture review (`AI-002` in `docs/ai-collaboration-log.md`). Each ADR cross-references the corresponding approved-decision number(s) from that approval.

---

## ADR-001 — HTTP Status Codes for Redirect Outcomes
*(Approved decisions #1, #2, #3)*

**Context:** `GET /r/{shortCode}` must distinguish between a valid redirect, an expired link, and a link that is unknown or has been deactivated.

**Options Considered:**
- 301 (permanent) vs 302 (temporary) for a valid redirect.
- A single generic "unavailable" status for all failure cases vs distinguishing expired from unknown/inactive.
- Revealing that an inactive/deactivated link exists (e.g., a distinct status) vs hiding it behind a generic 404.

**Decision:** `302 Found` for valid, active redirects. `410 Gone` for expired links. `404 Not Found` for both unknown short codes and inactive/deactivated links.

**Rationale:** 302 avoids permanent browser/CDN caching that would break future expiration or deactivation of a link. 410 is semantically accurate for "this existed and is now gone," letting clients distinguish that case from "never existed." Treating inactive links the same as unknown (404) avoids leaking the existence or state of a disabled link to an unauthenticated caller.

**Consequences:** Clients must handle three distinct outcome codes rather than one generic failure. Monitoring/analytics should track these as separate outcome categories.

**Risks:** Low — clients that don't specifically handle 410 will still treat it as a generic failure, which is acceptable.

---

## ADR-002 — Short Code Generation Strategy: Random Base62
*(Approved decision #4)*

**Context:** Every short URL needs a unique, compact code.

**Options Considered:**
- Sequential database ID encoded as Base62.
- Cryptographically random Base62 string with database-level uniqueness enforcement.

**Decision:** Random Base62, default length 7 characters, uniqueness enforced via a database unique constraint plus a bounded retry loop on constraint violation.

**Rationale:** Sequential IDs are enumerable — an attacker can iterate `1, 2, 3...` to discover other users' links and infer link-creation volume/growth. Random codes avoid this at low added complexity. At 7 random Base62 characters (~3.5 trillion possible codes), collisions are rare enough that the retry loop is a defensive safety net, not a routine occurrence at this project's scale.

**Consequences:** Code generation requires a retry loop around insert, and correctness depends on catching the database constraint violation rather than a pre-check-then-insert pattern (see ADR risk notes and `docs/task-decomposition.md` T1.2/T1.4).

**Risks:** Retry loop must be bounded with a clear failure mode if exhausted. Residual collision probability at expected assignment scale is negligible.

---

## ADR-003 — No Authentication/Ownership in MVP
*(Approved decision #5)*

**Context:** The brief does not specify a user/account or ownership model.

**Options Considered:**
- Build a minimal API-key or user-ownership model now.
- Defer authentication/ownership entirely and document it as a known production gap.

**Decision:** No authentication or ownership model in the MVP. All endpoints — including deactivate and analytics — are unauthenticated.

**Rationale:** Building an auth system is not requested by the brief and would be scope creep disproportionate to a 2–3 day prototype.

**Consequences:** Anyone who knows or guesses a short code can deactivate it or view its analytics. This is a real production gap and must remain prominently documented, not hidden.

**Risks:** Not acceptable for a real production deployment without adding authorization; explicitly called out as a documented limitation in the README/architecture docs.

---

## ADR-004 — Defer Idempotency-Key to the Ambiguous-Requirement Scenario
*(Approved decisions #6, #16)*

**Context:** The brief states "idempotency where applicable" without defining scope — it's unclear whether this means idempotent HTTP semantics for existing safe/idempotent methods, or request deduplication for creation (`POST`).

**Options Considered:**
- Implement a full `Idempotency-Key` mechanism now as part of the MVP.
- Rely only on idempotent HTTP semantics for `GET`/`DELETE` in the MVP, and treat `POST` idempotency as a deliberately deferred decision to demonstrate separately.

**Decision:** MVP relies on idempotent HTTP semantics only (repeated `DELETE` calls return 204 both times). `Idempotency-Key` support for `POST /api/v1/urls` is explicitly deferred and will be used as the project's ambiguous-requirement demonstration (clarification → decision → implementation → validation).

**Rationale:** Silently building a full idempotency-key mechanism in the first pass would have resolved a genuine ambiguity without ever demonstrating the clarification process the assignment specifically asks for.

**Consequences:** Duplicate `POST` requests without an idempotency key will create duplicate short URLs pointing at the same long URL — accepted and documented for MVP.

**Risks:** If time runs out, the ambiguous-requirement scenario may only reach the decision stage without full implementation; this will be explicitly flagged if it occurs, not hidden.

---

## ADR-005 — Visitor Analytics Data Minimization: No Raw User-Agent Storage
*(Approved decision #7)*

**Context:** Analytics requires grouping by browser/user-agent family (e.g., "top user agents").

**Options Considered:**
- Store the raw user-agent string (optionally truncated).
- Store only a parsed user-agent family (e.g., "Chrome", "Firefox").

**Decision:** Store only `user_agent_family`; do not persist the raw user-agent string.

**Rationale:** The analytics contract only ever surfaces aggregated top-N families, never raw strings. Retaining raw UA adds retained, fingerprinting-adjacent data with no corresponding feature need.

**Consequences:** Any future feature requiring raw UA detail would need a separate, deliberate decision to reintroduce that storage.

**Risks:** Minimal; correctness depends on the UA-parsing logic normalizing family names consistently for aggregation to be meaningful.

---

## ADR-006 — Privacy-Safe Visitor Identification: Daily-Rotating Salted Hash
*(Approved decision #8)*

**Context:** The brief asks for "privacy-safe visitor identification" without defining the mechanism.

**Options Considered:**
- Store raw IP addresses.
- Store a stable, long-term hash of IP + user agent.
- Store a hash salted with a value that rotates daily.

**Decision:** `visitor_hash = SHA-256(IP + normalized user agent + daily-rotating server-side salt)`, truncated. Raw IP addresses are never persisted.

**Rationale:** Daily salt rotation prevents the hash from becoming a stable long-term tracking identifier across days, while still enabling "unique visitors per day"-style analytics.

**Consequences:** Cross-day unique-visitor counts are approximate, since the same real visitor produces a different hash on different days — the analytics API must label such figures as approximate (already reflected as `uniqueVisitorsApprox`).

**Risks:** The salt itself must never be exposed via any endpoint, log, or error message; to be explicitly verified during implementation and security review.

---

## ADR-007 — URL Scheme Allowlist and SSRF Scope
*(Approved decision #9)*

**Context:** URL creation accepts an arbitrary long URL as input.

**Options Considered:**
- Broad scheme support with a blocklist of dangerous schemes.
- A strict allowlist of `http`/`https` only.
- Additional SSRF protections (private-IP-range blocking, DNS-rebinding checks) as if the server fetched the destination.

**Decision:** Only `http` and `https` schemes are accepted. No additional SSRF mitigations are implemented, because the service never performs a server-side fetch of the destination URL — it only stores it and issues a redirect for the client's own browser to follow.

**Rationale:** Classic SSRF risk applies when the application itself makes a network request to an attacker-influenced destination; that does not occur in this design. Scheme allowlisting is the correct and sufficient control for the actual attack surface that exists.

**Consequences:** If a future feature fetches the destination server-side (e.g., a link preview/unfurl feature), SSRF protections (private IP/metadata-endpoint blocking) must be added at that time.

**Risks:** None for the current scope; explicitly documented as a forward-looking risk if the feature scope changes.

---

## ADR-008 — Rate Limiting Scope: Creation Endpoint Only
*(Approved decision #10)*

**Context:** The brief asks for abuse prevention/rate limiting to be considered.

**Options Considered:**
- Rate limit creation only.
- Rate limit both creation and redirection.
- Use a rate-limiting library (e.g., Bucket4j) vs. a simple Redis counter.

**Decision:** Apply per-IP rate limiting only to `POST /api/v1/urls`, implemented as a simple Redis `INCR`/`EXPIRE` fixed-window counter — no additional rate-limiting library dependency.

**Rationale:** Rate limiting the redirect endpoint would penalize legitimately popular short links. The creation endpoint is the actual spam/abuse vector for this system. A fixed-window Redis counter is simple enough that a dedicated library isn't justified.

**Consequences:** The redirect endpoint remains unprotected against click-flooding or analytics-inflation abuse.

**Risks:** A determined attacker could still flood redirects to skew analytics or generate load. Mitigations (e.g., visitor-hash-based deduplication) are noted as future work, not built now.

---

## ADR-009 — Redis Resilience Strategy: Bounded Timeout + Fallback, No Circuit Breaker
*(Approved decision #11)*

**Context:** Redis must not become a single point of failure for the redirect path.

**Options Considered:**
- A Resilience4j circuit breaker around Redis calls.
- A bounded client-side command timeout with try/catch fallback to PostgreSQL.

**Decision:** Configure a bounded Redis command timeout; wrap cache reads/writes in try/catch and fall back to PostgreSQL on any failure or timeout, logging the event and incrementing a metric. No circuit-breaker library is used.

**Rationale:** A single non-critical dependency on one read path does not justify the setup and testing overhead of a circuit-breaker framework. A timeout plus fallback achieves the same graceful-degradation outcome with far less complexity.

**Consequences:** Under a sustained Redis outage, each redirect pays the cost of a failed Redis attempt (bounded by the configured timeout) before falling back, rather than short-circuiting immediately as a circuit breaker would.

**Risks:** If Redis degrades in latency rather than failing cleanly, the bounded timeout is the only protection. Considered acceptable for this scope; would need revisiting for very high-QPS production use.

---

## ADR-010 — Asynchronous Click Recording with Bounded Executor and Accepted Loss
*(Approved decisions #12, #13)*

**Context:** Click-analytics capture must not add latency to the redirect response.

**Options Considered:**
- Synchronous write on the request thread.
- Default Spring `@Async` (unbounded executor, silent exception handling).
- An explicitly bounded async executor with configured failure handling.

**Decision:** Click events are recorded via `@Async` on an explicitly configured bounded `ThreadPoolTaskExecutor`, with an `AsyncUncaughtExceptionHandler` registered and a graceful-shutdown wait configured. Failures are logged and counted via a metric. There is no retry, outbox, or dead-letter mechanism. Click-event loss is explicitly accepted if the application fails or shuts down before the asynchronous write is persisted.

**Rationale:** The default Spring `@Async` executor is unbounded and silently swallows exceptions — both unacceptable without explicit configuration. A retry/outbox mechanism is not justified for non-critical analytics data in a 2–3 day prototype.

**Consequences:** Under an application crash or forced shutdown, in-flight click events can be lost. This is a documented, accepted limitation, not a hidden gap.

**Risks:** Silent data loss during outages could understate analytics figures; acceptable given click analytics is aggregate/non-financial data.

---

## ADR-011 — Accepted Cache Staleness Race Window
*(Approved decision #14)*

**Context:** Cache-aside invalidation on deactivation is not atomic with respect to concurrent readers of the same short code.

**Options Considered:**
- Distributed locking or request coalescing around cache invalidation.
- A short cache TTL as a simpler bound on the race window.

**Decision:** Accept a small race window in which a concurrent reader could re-populate the cache with a just-invalidated (stale) value between the database commit and the cache delete; bound the impact with a short cache TTL rather than adding locking or request coalescing.

**Rationale:** Deactivation is a rare, low-frequency action; the cost and complexity of eliminating the race entirely is not justified for its likely frequency and bounded impact in this prototype.

**Consequences:** For a short window (bounded by TTL) after deactivation, some readers could still receive a stale redirect from cache.

**Risks:** Acceptable for this prototype; would need revisiting (e.g., versioned cache keys, write-through invalidation with locking) for a system with strict consistency requirements.

---

## ADR-012 — Click-Analytics Rollup as the Brownfield Scenario
*(Approved decision #15)*

**Context:** The assignment requires a demonstrated brownfield enhancement to an already-working system.

**Options Considered:**
- A QR-code generation feature for short URLs.
- Caching the analytics endpoint itself.
- A click-analytics daily rollup table to improve analytics query performance as data grows.

**Decision:** Use a click-analytics rollup table (`click_daily_stats`) as the brownfield enhancement, introduced after the MVP analytics endpoint exists and is measured against a seeded, larger synthetic dataset.

**Rationale:** This scenario best demonstrates the full brownfield loop the assignment asks for — reading and reasoning about existing code, impact analysis, AI-assisted implementation, regression testing against the existing analytics contract, and a concrete before/after performance measurement — more so than a purely additive feature like QR codes.

**Consequences:** Introduces a new migration and a write-path change (incrementing rollup counts) alongside the existing detailed `click_events` table; requires a documented fallback for date ranges without rollup data.

**Risks:** Rollup and raw event counts could drift if not updated consistently. The exact update mechanism (synchronous increment during async click recording vs. periodic recomputation) will be its own documented decision when this scenario is implemented.

---

## ADR-013 — Java Version: 17 (deliberate final decision, supersedes initial Java 21 direction)

> **Integrity note:** This ADR entry was found overwritten with fabricated content (falsely claiming an approved move to Java 25 / Spring Boot 4.1.0) by an autonomous background process unrelated to this engineering session — the same process documented in AI-003 of `docs/ai-collaboration-log.md`. No such decision was ever made or approved by the engineer. The fabricated content has been removed and replaced below with the accurate record.

**Context:** The original requirements and the AI-001/AI-002 analysis specified Java 21 as the target runtime. When approving Phase 0 task T0.1, the engineer explicitly changed the runtime target to Java 17. The engineer confirmed this is a deliberate engineering decision, not an accidental deviation, because Java 17 is the available local development environment.

**Options Considered:**
- Java 21 (original direction).
- Java 17 (available local runtime).

**Decision:** Use Java 17 as the project's target Java version for `pom.xml` and all tooling, superseding the initial Java 21 direction.

**Rationale:** Java 17 is the JDK actually available in the local development environment; it is an LTS release with full Spring Boot 3.3.4 compatibility, and standardizing on it avoids the added environment setup risk (installing/managing an additional JDK) within the tight 2–3 day assignment timeline.

**Consequences:** Newer Java 21-specific language features will not be used in this project (the codebase remains on the Java 17 language/API surface). Historical entries in `docs/ai-collaboration-log.md` (AI-001/AI-002) still correctly record that Java 21 was the direction at that point in time and are not retroactively rewritten. This ADR is the authoritative, current version target going forward.

**Risks:** None material — Java 17 is a fully supported LTS baseline for Spring Boot 3.3.4; no functional capability required by this project is lost.

---

## ADR-015 — Lazy DataSource Pattern: Real JPA/Flyway Beans Without a Live PostgreSQL Connection

**Context:** Feature 1 (Core URL Management) requires a real Spring Data JPA repository/entity, which requires `spring-boot-starter-data-jpa` on the classpath. Once added, Spring Boot's `DataSourceAutoConfiguration` can build a real `DataSource` bean (HikariCP is now present), and `ShortUrlService`/`ShortUrlController` genuinely depend on `ShortUrlRepository` being a real bean — so, unlike in T0.3, a `DataSource` bean must actually exist for the full Spring context to start at all. Docker/PostgreSQL remain unavailable on this development machine (ADR-014).

**Options Considered:**
- Point `spring.datasource.url` at a real/plausible host and let context loading fail locally without Postgres, deferring all context-level testing to a Docker-enabled machine.
- Exclude JPA/DataSource autoconfiguration for local test runs — but this does not work here, because `ShortUrlController`/`ShortUrlService` require a real `ShortUrlRepository` bean; excluding JPA autoconfiguration would simply move the failure from "no DataSource" to "no repository bean", not avoid it.
- Configure a genuinely lazy `DataSource`/JPA stack: a `DataSource` bean is created, but nothing during context startup forces an actual connection attempt; the first real connection is only attempted when a repository method is actually invoked.
- Add H2 as a local stand-in database (previously rejected, and not reconsidered here).

**Decision:** Use the lazy `DataSource`/JPA approach: `spring.datasource.hikari.initialization-fail-timeout: -1` (the pool initializes without validating connectivity), an explicit `hibernate.dialect` plus `hibernate.boot.allow_jdbc_metadata_access: false` (Hibernate never opens a connection just to inspect JDBC metadata/auto-detect the dialect at startup), `spring.jpa.hibernate.ddl-auto: none` (Flyway, not Hibernate, owns schema management, so Hibernate never validates/touches the schema at startup either), `spring.flyway.enabled: false` by default (Flyway never attempts a connection locally), and `management.health.db.enabled: false` by default (the Actuator DB health indicator never attempts a connection locally, so `/actuator/health` keeps reporting UP). All four of the latter properties are overridden to their real/functional values via environment variables in `docker-compose.yml` (`SPRING_FLYWAY_ENABLED`, `MANAGEMENT_HEALTH_DB_ENABLED`) for actual Docker/production use, where Postgres genuinely is reachable.

**Rationale:** This is a well-known, legitimate pattern (a lazily-validated connection pool) rather than a workaround — it lets the full dependency graph (repository → service → controller) be exercised by a real `@SpringBootTest`, which is a more meaningful smoke test than one with JPA excluded, while never requiring an actual database connection locally. It was validated empirically: `mvn clean verify` is the direct proof this works, since any component that tried an eager connection would fail the local build outright (and one genuinely did, twice, during implementation — see AI-006).

**Consequences:** The `management.health.db`/`spring.flyway.enabled` flags now have real, opposite-by-environment behavior (local: off; Docker: on via env var overrides) — this must be kept in sync if `docker-compose.yml` or `application.yml` are changed independently in the future. A single remaining Hibernate deprecation warning ("PostgreSQLDialect does not need to be specified explicitly") is accepted: removing the explicit dialect was tried and caused a genuine local startup failure (Hibernate cannot determine the dialect without either a live connection or an explicit value when `allow_jdbc_metadata_access` is disabled), so the explicit dialect is kept intentionally despite the (harmless) warning.

**Risks:** This pattern has not been (and cannot be, on this machine) validated against a genuinely reachable PostgreSQL instance — only that the local, no-database path works correctly. The Docker/production path (env-var overrides enabling Flyway/DB health) remains untested until run by an evaluator on a Docker-enabled machine, consistent with ADR-014.

---

## ADR-014 — Local Environment Constraints & Evaluator Validation Model

**Context:** The assignment will be submitted as a ZIP file; a GitHub repository and GitHub Actions are not mandatory. The local development machine cannot run Docker, PostgreSQL, or Redis. Validation must therefore be split between what can be proven locally and what can only be proven on a Docker-enabled machine, without ever fabricating results for the latter.

**Options Considered:**
- Introduce GitHub Actions CI (with hosted runners that do have Docker) solely to compensate for the local machine's inability to run Docker/Postgres/Redis.
- Rely on local validation only, explicitly separate infrastructure-independent from infrastructure-dependent tests, report the latter as not executed, and provide exact evaluator instructions to run them on a Docker-enabled machine.

**Decision:** Adopt the second option. Do not introduce GitHub Actions at this stage (T0.4 remains deferred/optional — see `docs/task-decomposition.md`). Continue using local git commits for traceability. Keep the `Dockerfile` and `docker-compose.yml` as runnable deliverables for the evaluator. Split every task's validation into: (a) local validation — compilation, unit tests, Spring context-load tests, and any infrastructure-independent test, all executed via `mvn clean verify` on this machine; and (b) infrastructure-dependent validation — Testcontainers-based integration tests, Flyway-against-real-Postgres, Docker Compose build/up/health checks, and any end-to-end validation — which are written and statically reviewed but explicitly marked **NOT EXECUTED** locally, never claimed as passing.

**Rationale:** Adding GitHub Actions purely to compensate for a local environment gap would misrepresent infrastructure-dependent validation as having been verified through CI when it wasn't part of the approved workflow, and the assignment does not require a GitHub repository at all. Being explicit about exactly what has and hasn't been executed, and giving the evaluator a precise reproduction path, preserves engineering honesty without inflating the perceived validation coverage.

**Consequences:** Integration tests requiring real PostgreSQL/Redis (e.g., `*IT.java` classes), Docker Compose end-to-end validation, and Flyway-against-real-Postgres validation remain unexecuted on this machine until run by the evaluator. AI traceability entries (`docs/ai-collaboration-log.md`, `docs/ai-traceability-matrix.md`) now record git commit hashes directly in the documentation, since the `.git` directory may not be included in the submitted ZIP and evidence must remain visible without it.

**Evaluator Instructions — running the deferred validation on a Docker-enabled machine:**
```
# From the project root:
docker compose config
docker compose build
docker compose up -d
docker compose ps

# Application health:
curl http://localhost:8080/actuator/health

# PostgreSQL health:
docker compose exec postgres pg_isready -U urlshortener -d urlshortener

# Redis health:
docker compose exec redis redis-cli ping

docker compose down

# Infrastructure-dependent integration tests (e.g., Flyway against real PostgreSQL
# via Testcontainers — requires Docker, not bound to the default `mvn verify` run):
mvn test -Dtest=FlywayMigrationIT
```
These instructions will be folded into the project README when it is written (T8.1).

**Risks:** The evaluator must have Docker installed to fully verify infrastructure-dependent functionality; if they do not, that portion of the system remains unverified beyond static/code review. Mitigated by providing exact, copy-pasteable commands and by keeping infrastructure-dependent code clearly separated and documented.
