# Ambiguous Requirement Scenario — Idempotency-Key

This is a **design exercise**. No production code implementing Idempotency-Key support exists in this repository — this document analyzes the ambiguity in the original requirement and designs the resolution a follow-up engineering effort would build.

## 1. Original Requirement

> "Support idempotent creation semantics where applicable."

This sentence appeared in the original assignment brief with no further elaboration — no specified header name, no specified scope (which endpoint(s)?), no specified conflict-detection semantics, and no specified retention/expiry policy for idempotency records.

## 2. Why This Requirement Is Ambiguous

- **"Where applicable" does not say where it is applicable.** `POST /api/v1/urls` is the only endpoint that creates a new resource, but is idempotency even meaningful there? `DELETE /api/v1/urls/{shortCode}` is *already* idempotent by design (repeated calls return `204`, see ADR — deactivation is a no-op if already inactive), so "where applicable" plausibly means "creation only," but the brief does not say so explicitly.
- **"Idempotent creation" is itself overloaded.** At least three different things could be meant:
  1. *Duplicate-submission safety*: if a client retries the same logical create request (e.g. after a network timeout, unsure if the first attempt succeeded), the server should not create two different short URLs for the same intent — it should return the *original* result.
  2. *Content-based deduplication*: creating a short URL for the same `longUrl` twice should return the *same* short code, regardless of retry semantics (i.e. treating `longUrl` itself as the idempotency key).
  3. *Custom-alias idempotent PUT-like semantics*: re-"creating" the same custom alias with the same `longUrl` should succeed as a no-op rather than returning `409 Conflict`.
- **No specified mechanism.** Standard practice (Stripe-style `Idempotency-Key` header) requires a client-supplied unique key, but the brief never says the client provides one, nor whether the server should derive one internally.
- **No specified retention/expiry.** If a client-supplied key is used, how long must the server remember it before treating the same key as "new" again? Forever? A rolling window? Unspecified.
- **No specified conflict behavior.** If the same `Idempotency-Key` is replayed with a *different* request body (e.g. a different `longUrl`), should that be an error, or should the original response simply be returned regardless of the new body? Standard practice treats this as an error (`422`/`409`), but the brief doesn't say so.

## 3. Possible Interpretations

| # | Interpretation | Implication |
|---|---|---|
| A | Client-supplied `Idempotency-Key` header on `POST /api/v1/urls`, server stores `(key → response)` and replays on retry | Matches industry-standard practice (Stripe, PayPal); requires a new persistence concept (idempotency-key store with expiry) |
| B | Content-based dedup: identical `longUrl` (± custom alias) always maps to the same short code | Simpler, no new header/storage, but changes product behavior (two independent "shorten this URL" requests from different users would collide) — likely not what a URL shortener product wants, since re-shortening the same URL for a different purpose/campaign is a legitimate, common use case |
| C | Idempotent custom-alias creation only: re-POSTing the same alias + same `longUrl` succeeds as a no-op instead of `409` | Narrower scope, addresses a real specific pain point (retry-after-timeout on alias creation) without redefining the whole creation semantics |
| D | No true idempotency; rely on existing `409 Conflict` on duplicate custom alias as "good enough" duplicate protection | Zero new work, but does not actually solve the duplicate-submission-on-network-retry problem for generated (non-alias) codes, which is arguably the more common real-world case |

## 4. Engineering Options

1. **Full Stripe-style `Idempotency-Key` header (Interpretation A).** Client supplies `Idempotency-Key: <client-generated-uuid>`. Server stores a mapping of `(idempotency_key) → (request fingerprint, response body, status code, created_at)` with a TTL (e.g. 24 hours, a common industry default). On a replayed key: if the request fingerprint (e.g. a hash of `longUrl`/`customAlias`/`expiresAt`) matches, return the stored response unchanged (same status, same body) without re-executing the creation logic; if it does not match, return `422 Unprocessable Entity` ("Idempotency-Key reused with a different request body"). Requires a new table (or a Redis-backed store, given Redis is already an approved best-effort cache dependency — though a *correctness-critical* idempotency store arguably should not live only in best-effort Redis, per ADR-009/ADR-011's "Redis is never the source of truth" principle, which would need explicit revisiting for this use case).
2. **Content-based dedup (Interpretation B).** Add a unique constraint/lookup on `longUrl` (or a hash of it, since `longUrl` is unbounded — well, bounded to 2048 chars, but still large for an index) and short-circuit creation if an active, non-expired short URL already exists for that exact `longUrl`. Rejected as the primary mechanism (see below) — changes product semantics, not just retry-safety.
3. **Alias-scoped idempotent no-op (Interpretation C).** On `409` (alias already exists), before returning the conflict, check whether the existing record's `longUrl` matches the request's `longUrl`; if so, return the existing record's `201`-shaped response instead of `409`. Narrow, low-risk, directly addresses "I retried my alias-creation request and don't want a spurious conflict."
4. **Do nothing beyond existing behavior (Interpretation D).** Document the gap explicitly rather than partially/ambiguously solving it.

## 5. Chosen Solution

**Option 1 (full `Idempotency-Key` header support on `POST /api/v1/urls`), scoped narrowly, is the recommended future direction** — but is **deliberately not implemented now**, per this feature's explicit scope. The reasoning for choosing this option over the alternatives, to be implemented later:

- It is the industry-standard, well-understood pattern for exactly this ambiguity ("client retried an unclear-outcome request"), so it resolves the ambiguity in a way any future engineer or API consumer will recognize immediately, rather than inventing bespoke semantics.
- Unlike content-based dedup (Option 2), it does not change the product's meaning of "create a short URL" — two independent, unrelated requests for the same `longUrl` still correctly produce two independent short codes, which matches how URL shorteners are actually used (the same destination shortened multiple times for different campaigns/contexts is normal, not a duplicate to be collapsed).
- Unlike the narrow alias-only fix (Option 3), it also protects the more common case: generated (non-alias) code creation retried after a client-side timeout, which Option 3 does not address at all.
- It requires a genuinely new, deliberate design decision (where does the idempotency record live — PostgreSQL for correctness, given Redis is explicitly "never the source of truth" per ADR-009/ADR-011?) that deserves its own focused implementation effort and its own ADR, rather than being bolted on as an afterthought inside an unrelated feature.

**Design sketch for future implementation** (not built now):
- New optional request header `Idempotency-Key` (client-generated, e.g. a UUID), honored only on `POST /api/v1/urls`.
- New table `idempotency_keys (key TEXT PRIMARY KEY, request_fingerprint TEXT NOT NULL, response_status INT NOT NULL, response_body JSONB NOT NULL, created_at TIMESTAMPTZ NOT NULL)` in PostgreSQL (not Redis) — because unlike the redirect cache or rate limiter, an idempotency record is correctness-critical (returning a *different* short code for a retried request is a real product bug, not a performance detail), so it must live in the same source-of-truth store as the rest of the write path, consistent with the existing "Redis is never authoritative" principle rather than in tension with it.
- `request_fingerprint` = a hash of the normalized request body (`longUrl` + `customAlias` + `expiresAt`), used to detect key-reuse-with-different-body.
- A scheduled cleanup (or a `created_at`-based query filter) expires idempotency records after a fixed retention window (e.g. 24 hours), matching common industry practice, rather than retaining them indefinitely.
- Absence of the header preserves all current behavior exactly — this is additive, opt-in, backward-compatible.

## 6. Rejected Alternatives

- **Content-based dedup (Option 2):** rejected as the primary mechanism because it silently redefines what "create a short URL" means (collapsing distinct, unrelated shorten-requests for the same destination URL into one record) — a product-semantics change disguised as a reliability fix. Could still be offered later as a distinct, explicitly-named feature ("reuse existing short code for identical URL") if a real product need for it emerges, but that is a different feature from idempotent retry-safety.
- **Alias-only idempotent no-op (Option 3):** rejected as the *sole* solution because it leaves the more common generated-code creation path with no retry-safety at all; could still be layered on top of Option 1 later as a minor UX nicety (avoiding a `409` for an identical alias-retry), but does not replace the need for a general mechanism.
- **Do nothing (Option 4):** rejected as a final answer (the ambiguity and the underlying reliability gap are real and worth solving eventually) but is, pragmatically, the correct choice **for this assignment's actual implemented scope** — better to explicitly defer and document a well-reasoned future design than to rush a partial, ambiguous implementation under time pressure.

## 7. Risks

- **If implemented naively in Redis** (reusing the existing cache infrastructure for convenience): an idempotency record could be evicted or lost on a Redis restart/eviction, causing a replayed request to be treated as new and creating a duplicate short code — silently violating the entire point of the feature. This is why PostgreSQL, not Redis, is the recommended store above.
- **Fingerprint collisions or under-specification:** if the request fingerprint does not cover every field that affects the response (e.g. forgetting `expiresAt`), two meaningfully different requests could be incorrectly treated as "the same" replay and return a stale/wrong response.
- **Unbounded idempotency-key storage growth** if no expiry/cleanup is implemented — an operational risk (unbounded table growth) very similar in shape to the `click_events` growth problem analyzed in `docs/brownfield-scenario.md`.
- **Client misuse:** clients that reuse the same `Idempotency-Key` across genuinely different logical requests (contrary to the header's intent) would receive confusing `422` errors or stale responses; this is a documented client-contract responsibility in every real-world implementation of this pattern, not something the server can fully prevent.

## 8. Future Implementation Approach

1. Add ADR documenting the choice of PostgreSQL (not Redis) for the idempotency store and the chosen retention window, before writing code — this is exactly the kind of decision this project's process treats as requiring an explicit, reviewed ADR (see `docs/architecture-decisions.md` for the pattern).
2. Add a Flyway migration for `idempotency_keys`.
3. Add request-fingerprinting and a `ShortUrlService`/controller-level interceptor (or a dedicated filter) that checks for an existing key before executing creation logic, and stores the response after.
4. Add a scheduled cleanup task (or rely on a query-time filter plus periodic `DELETE ... WHERE created_at < now() - retention`) for expiry.
5. Add tests: same key + same body → same response, no duplicate row created; same key + different body → `422`; different keys → independent creations; missing header → unchanged existing behavior; expired key → treated as new.
6. Document the header, its optionality, and its retention window in the OpenAPI spec and README, following the same documentation rigor already applied to every other endpoint in this project.
