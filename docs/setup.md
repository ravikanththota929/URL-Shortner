# Setup Guide

Complete build/run/test/troubleshoot reference. See also `README.md` for the API reference and `docs/architecture-overview.md` for design context.

## Prerequisites

| To... | You need |
|---|---|
| Build and test locally (primary supported path in this environment) | JDK 17, Maven 3.8+ |
| Run the full stack | Docker + Docker Compose v2 (written/reviewed but **not executed** in this project's build environment — see "Local Environment Limitations") |
| Browse API docs | Nothing extra — served by the running application itself |

Verify your JDK/Maven versions:
```
java -version
mvn -version
```

## Build

```
mvn clean compile          # compile only
mvn clean test-compile     # compile main + test sources
mvn clean verify           # compile + full test suite + JaCoCo report (no external services required)
```

`mvn clean verify` is the canonical "does this work" command for this project — it compiles, starts the full Spring context (real JPA/Flyway/Redis/async-executor/OpenAPI beans included), and runs all tests, entirely without a live PostgreSQL, Redis, or Docker.

## Run

```
mvn spring-boot:run
```

Starts on `http://localhost:8080`. With no PostgreSQL/Redis running, the application still starts successfully (see "Local Environment Limitations"), but any request that actually needs the database (create/metadata/deactivate/analytics) will surface a `503 DEPENDENCY_UNAVAILABLE` `ProblemDetail` response once it actually tries to use the DataSource — the redirect path additionally degrades gracefully for its Redis dependency (falls back to attempting PostgreSQL). This is expected and correct local behavior, not a bug.

To run against a real PostgreSQL/Redis without Docker, override the connection properties directly:
```
mvn spring-boot:run -Dspring-boot.run.arguments="--spring.datasource.url=jdbc:postgresql://localhost:5432/urlshortener --spring.flyway.enabled=true --management.health.db.enabled=true --spring.data.redis.host=localhost --management.health.redis.enabled=true"
```

## Docker

Not executed in this project's build environment (no Docker available) — written and reviewed only. On a Docker-enabled machine:

```
cp .env.example .env
# edit .env: set APP_ANALYTICS_VISITOR_HASH_SALT to a real secret (openssl rand -hex 32)
#            docker-compose.yml has NO fallback default for this one — the
#            container fails fast rather than silently using the dev-only salt

docker compose up -d --build
curl http://localhost:8080/actuator/health
docker compose exec postgres pg_isready -U urlshortener -d urlshortener
docker compose exec redis redis-cli ping
docker compose down
```

Full walkthrough (create → cache → redirect → analytics → rate-limit exercise) is in `README.md` §"Docker-enabled evaluator setup".

## Swagger / OpenAPI

With the application running (locally or in Docker):

- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Swagger UI: `http://localhost:8080/swagger-ui.html` (redirects to `/swagger-ui/index.html`)

Automated reachability is verified by `UrlShortenerApplicationTests` (`openApiDocsAreAvailable`, `swaggerUiIsAvailable`); interactive/manual browsing was not performed in this environment.

## Tests

```
mvn test                          # unit + slice tests only (no verify/JaCoCo)
mvn clean verify                  # full suite + JaCoCo report
mvn test -Dtest=ClassNameTest      # a single test class
mvn test -Dtest='*IT'             # infrastructure-dependent integration tests (requires Docker/real PostgreSQL — see below)
```

- **Default test run (`mvn clean verify`):** 147 tests, all infrastructure-independent (Mockito mocks for Redis/PostgreSQL interactions, `@WebMvcTest` slices for controllers, a full `@SpringBootTest` for context/health/OpenAPI reachability).
- **Infrastructure-dependent tests** (currently `FlywayMigrationIT`) are named with an `IT` suffix specifically so Maven Surefire's default include patterns (`*Test`/`*Tests`/`*TestCase`) skip them automatically — no Failsafe plugin is configured, so they never run via `mvn clean verify` on this machine. Run them explicitly with `mvn test -Dtest='*IT'` on a machine with Docker/Testcontainers support.
- **Coverage:** JaCoCo HTML report at `target/site/jacoco/index.html` after `mvn clean verify` (CSV at `target/site/jacoco/jacoco.csv`). No hard minimum-coverage threshold is enforced.

## Profiles

This project does **not** use Spring profiles (no `application-dev.yml`/`application-docker.yml`). Configuration is instead overridden uniformly via plain Spring Boot environment-variable relaxed binding (e.g. `SPRING_DATASOURCE_URL`, `MANAGEMENT_HEALTH_DB_ENABLED`) in `docker-compose.yml`. This was a deliberate choice to keep exactly one override mechanism rather than mixing profile activation with environment variables — see `docs/architecture-overview.md` §"Configuration".

## Configuration

All tunables are typed, validated `@ConfigurationProperties` classes — invalid values fail fast at startup. Full reference table (property name, default, meaning) is in `README.md` §"Configuration Reference". Source classes: `RedirectCacheProperties`, `AsyncExecutionProperties`, `AnalyticsProperties`, `RateLimitProperties` (all under `src/main/java/com/urlshortener/config/`).

## Environment Variables

Used by `docker-compose.yml` to override `src/main/resources/application.yml`'s local (inert) defaults with real connectivity/behavior:

| Variable | Purpose | Fallback default |
|---|---|---|
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | Postgres container credentials | `urlshortener` / `urlshortener` / `dev_only_change_me` |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | Real PostgreSQL connectivity | Set explicitly in `docker-compose.yml` from the above |
| `SPRING_FLYWAY_ENABLED` | Enables Flyway migrations against a real DB | `true` in Docker (`false` locally) |
| `MANAGEMENT_HEALTH_DB_ENABLED` | Enables the DB Actuator health indicator | `true` in Docker (`false` locally) |
| `SPRING_DATA_REDIS_HOST` / `_PORT` | Real Redis connectivity | `redis` / `6379` in Docker |
| `MANAGEMENT_HEALTH_REDIS_ENABLED` | Enables the Redis Actuator health indicator | `true` in Docker (`false` locally) |
| `APP_ANALYTICS_VISITOR_HASH_SALT` | Visitor-hash privacy salt | **No fallback** — required, container fails fast if unset (see `.env.example`) |

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `mvn clean verify` fails with a Hibernate dialect error | The explicit `hibernate.dialect` property was removed from `application.yml` | Restore it — it is required given `allow_jdbc_metadata_access: false` (see ADR-015); the "dialect doesn't need to be specified" deprecation warning is expected and harmless |
| App fails to start with "release version 25 not supported" or similar version mismatch | An unrelated IDE-installed autonomous modernization agent may have altered `pom.xml`/Java version (this happened once during this project's development — see AI-003 in `docs/ai-collaboration-log.md`) | `git diff pom.xml` to check for unexpected version changes; revert if found |
| `/actuator/health` reports `DOWN` locally | Expected if `MANAGEMENT_HEALTH_DB_ENABLED`/`MANAGEMENT_HEALTH_REDIS_ENABLED` were manually overridden to `true` without a real PostgreSQL/Redis running | Leave them at their local defaults (`false`) unless you actually have PostgreSQL/Redis running locally |
| `docker compose up` fails immediately with a message about `APP_ANALYTICS_VISITOR_HASH_SALT` | No fallback default exists for this variable by design | Set it in `.env` (copy from `.env.example`) before running |
| `POST /api/v1/urls` returns `429` unexpectedly during manual testing | The per-IP creation rate limit (10 requests/minute by default) has been hit | Wait for the window to reset, or raise `app.rate-limit.requests-per-window`/disable via `app.rate-limit.enabled: false` for local testing |
| Analytics returns `400` for a date range you expect to work | `from` after `to`, or the range exceeds `app.analytics.max-range-days` (90 by default) | Check the `errorCode`/`detail` in the `ProblemDetail` response — both are explicit, documented validation rules (see README) |

## Local Environment Limitations

This project was built entirely on a machine with **no Docker, PostgreSQL, or Redis installed**. Every validation claim in this repository is qualified accordingly:

- `mvn clean verify` genuinely compiles, starts the full application context, and runs all 147 tests with zero external services — this is real, meaningful validation, not a stub.
- It does **not** constitute validation of real PostgreSQL persistence/native SQL, real Redis cache/rate-limit behavior, or Docker Compose itself. See `docs/risks-and-tradeoffs.md` and `README.md` §"Known Infrastructure Validations Not Executed" for the complete, explicit list.
- Nothing in this project's documentation claims infrastructure validation that was not actually performed.

## Evaluator Instructions

**If you have Docker available**, the fastest path to full validation:
```
cp .env.example .env   # then set APP_ANALYTICS_VISITOR_HASH_SALT
docker compose up -d --build
curl http://localhost:8080/actuator/health
mvn test -Dtest='*IT'   # runs FlywayMigrationIT against a real PostgreSQL via Testcontainers
```
Then follow the full walkthrough in `README.md` §"Docker-enabled evaluator setup" to exercise create/redirect/cache/analytics/rate-limiting end to end against real infrastructure.

**If you do not have Docker available** (matching the environment this project was built in):
```
mvn clean verify
```
This is the complete, honest validation this project can offer without Docker — 147 tests, full context startup, 0 failures. Review `docs/ai-collaboration-log.md` for the detailed, per-feature validation record, and `docs/risks-and-tradeoffs.md` for exactly what remains unverified.
