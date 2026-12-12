# Productization Roadmap — Video Infrastructure as a Service

> **Purpose:** turn the current video-processing project into a secure, production-operable product that a customer can onboard to, integrate with, and pay for. This is a tracker-ready plan: import this Markdown into Notion, then assign owners/status/dates there.
>
> **Planning date:** 2026-11-15  
> **Status convention:** `[ ]` not started · `[~]` in progress · `[x]` complete · `[!]` blocked/deferred. Do not mark an item done based on code existing alone; use its acceptance criteria.

---

## 1. Product goal and first release

### Product statement

An API-first video infrastructure platform. A developer creates a workspace/project, obtains credentials, uploads VOD or starts a live stream, and integrates playback, processing status, webhooks, and optional AI capabilities without operating the video pipeline themselves.

### First customer outcome

> “I can sign up, create a project, copy an API key, upload a video, receive reliable processing events, play secure adaptive HLS, and query the video’s transcript. If I enable live, I can publish a stream, play it, end it, and watch the recording.”

### Recommended launch slices

- **Private alpha:** secure onboarding + VOD upload/transcode/playback + status polling/webhooks. Invite-only; no self-service public signup until the security and operations gates pass.
- **MVP / paid pilot:** VOD plus captions/transcript, moderation policy, AI question-answering/search with tenant isolation, metering/quotas, support/operational tooling.
- **Live beta:** add reliable RTMP ingest, live HLS playback, stream end/conversion, and moderation only after the full live lifecycle passes end-to-end tests.
- **Later:** live captions and AI, clips, translation, recommendations, per-customer dedicated deployments, enterprise compliance features.

**Speed rule:** ship the smallest dependable VOD product first. Keep live and advanced AI behind feature flags until the same reliability/security gates are met. Do not make a feature part of the launch promise merely because a worker or endpoint exists.

---

## 2. Target architecture and tenancy decision

### Two product planes

| Plane | Owns | Existing repo starting points |
| --- | --- | --- |
| **Control plane** | Signup/login, organizations/workspaces, projects/environments, API keys, roles, onboarding, webhook subscriptions/delivery, event catalog, quotas/usage, provisioning lifecycle, admin/support operations | `user`, `api_gateway`, `event_service`, `common-lib` |
| **Video data plane** | Uploads, media/assets, VOD/live ingest, transcoding, moderation/transcription/AI jobs, HLS packaging, key/cookie authorization, object storage/CDN, playback | `asset_onboarding`, VOD/live workers, `rtmp_server`, `moderation_worker`, `transcriber_worker`, `ai_service`, storage/CDN |

### Provision-on-demand: recommended MVP implementation

Treat onboarding as **provisioning a project**, not automatically creating a complete private copy of every dependency for every signup.

1. The shared control plane creates the project record in `PROVISIONING` and runs an idempotent provisioning workflow.
2. For MVP, assign it to a shared regional data plane with strict `orgId`/`projectId` isolation, project-scoped credentials, quotas, storage prefixes, and per-project configuration.
3. Start/scale worker capacity from queue demand; scale eligible workers down when idle. Keep durable shared services available where their cold-start cost/latency makes scale-to-zero unsafe.
4. Report a project as `ACTIVE` only after credentials, storage policy, routing/config, event delivery, and a health check are ready. On failure, expose a diagnosable state and retry/compensate safely.
5. Add **dedicated data-plane deployments** as a later isolation/enterprise option, provisioned from the same API and IaC modules.

This preserves the “no customer, no dedicated compute” goal without creating a database, Kafka cluster, Redis, RabbitMQ, gateway, and worker deployment for every free/idle customer. True scale-to-zero for an entire stack is a later optimization: prove its startup time, persistent-state model, networking, and cost before selling it.

### Non-negotiable architecture boundaries

- Every customer-owned record, job, event, webhook, object path, AI row, and usage record carries a trusted `orgId` and (where useful) `projectId`.
- The gateway derives identity from verified credentials; downstream services must not trust client-supplied tenant headers. Strip/overwrite internal identity headers at the edge.
- API services accept a stable public contract; internal events/jobs are versioned independently and never expose framework/model classes.
- Object storage is private by default. Uploads use short-lived, object-scoped upload grants; playback uses signed cookies/tokens or equivalent short-lived authorization.
- Long-running work is asynchronous, idempotent, retry-bounded, observable, and has a terminal failure state visible to the caller.
- Customer APIs never expose internal service addresses, bucket credentials, raw signing keys, queue details, or cross-tenant identifiers/data.

---

## 3. How to use this plan in Notion

Create a database named **Productization Backlog** with these properties:

| Property | Type | Suggested values |
| --- | --- | --- |
| Task | Title | Use the text after the task ID |
| ID | Text | e.g. `SEC-03` |
| Status | Status | Backlog, Ready, In progress, Review, Blocked, Done |
| Priority | Select | P0, P1, P2, P3 |
| Phase | Select | 0–9 below |
| Size | Select | XS, S, M, L (relative agent-sized scope, not calendar promise) |
| Depends on | Relation/text | Related task IDs |
| Area | Multi-select | Control plane, Data plane, Security, Reliability, DX, AI, Ops |
| Acceptance evidence | Text | PR/test/runbook/dashboard link |

Each task below has **ID · Priority · Size · dependencies**. Use the first checkbox in a task as its tracker status. A task can be split into smaller Notion issues if an agent cannot finish it in one focused PR.

### Priority meanings

- **P0:** security/data-isolation or core release blocker. No real customer traffic until done.
- **P1:** required for a trustworthy paid pilot or for the relevant feature to be advertised.
- **P2:** important scale/operability/product improvement; can follow MVP if explicitly accepted.
- **P3:** future differentiation or enterprise feature.

### Agentic execution rules

- Give coding agents **one task ID, its acceptance criteria, relevant contracts/files, and explicit out-of-scope notes** per task. Ask for a test and a concise change summary.
- Keep one human-owned integration task per vertical slice: review security assumptions, event compatibility, migrations, and end-to-end behavior.
- Do not parallelize changes to the same state machine, event schema, or database migration. Parallelize independent test suites, docs, SDK work, and isolated service fixes.
- Require agents to inspect current code and working-tree changes before editing; this repo may have active, uncommitted work. Do not overwrite user changes or treat this roadmap’s audit as proof that an issue is still present.
- Merge small PRs behind passing gates. Prefer reversible, additive migrations; avoid giant cross-repo “refactor everything” tasks.

---

## 4. Phase 0 — Product decisions and baseline

**Exit gate:** a thin, written v1 contract and a reproducible baseline exist. These tasks prevent spending agent time implementing incompatible assumptions.

- [ ] **PRD-01 · P0 · S · depends: —** Pick the initial customer/use case (e.g. SaaS platforms embedding VOD; specify buyer, developer, expected monthly volume, region, and success metric).
- [ ] **PRD-02 · P0 · S · depends: PRD-01** Freeze the MVP promise: VOD required; decide whether live is MVP or gated beta; choose exactly which AI feature(s) are in the first paid pilot.
- [ ] **PRD-03 · P0 · S · depends: PRD-02** Define product nouns and hierarchy: user → organization/workspace → project/environment → media/asset. Decide how existing organization and media records map to project IDs.
- [ ] **PRD-04 · P0 · S · depends: PRD-02** Define initial regions, data residency expectation, retention/deletion policy, supported source formats, output resolutions, max file size/duration, live protocol/latency target, and service support hours.
- [ ] **PRD-05 · P0 · S · depends: PRD-02** Define v1 API and event compatibility policy: versioning, idempotency headers, pagination, error envelope, request IDs, webhook delivery semantics, deprecation policy.
- [ ] **BASE-01 · P0 · S · depends: —** Establish a clean baseline: list deployable services, service ports/routes, build/test commands, required env vars, external dependencies, and known flaky tests. Add this to `docs/`.
- [ ] **BASE-02 · P0 · S · depends: BASE-01** Record a working-tree-aware issue review: reconcile `plans/to-fix.md`, `plans/todo.md`, tests, docs, and changes currently in progress. Mark fixed issues with test evidence; do not assume old audit line numbers still apply.
- [ ] **BASE-03 · P0 · S · depends: BASE-01** Make local setup repeatable from a fresh clone using documented example configuration and explicit external-service setup; verify Compose config without requiring committed secrets.
- [ ] **ARCH-01 · P1 · S · depends: PRD-03** Write target context/container diagram showing control plane, shared data plane, external cloud services, trust boundaries, and later dedicated-plane option.

---

## 5. Phase 1 — Security and tenant isolation (release gate)

**Exit gate:** automated cross-tenant tests pass for every public resource family; secrets are rotated; no known P0 auth bypass remains. Use `plans/to-fix.md` as the issue inventory and revalidate each finding first.

- [ ] **SEC-01 · P0 · S · depends: BASE-02** Scan tracked files and git history for private keys, signing keys, cloud credentials, default passwords, and sensitive logs. Revoke/rotate anything real or ever committed; remove private keys from tracked artifacts and add secret scanning in CI.
- [ ] **SEC-02 · P0 · S · depends: SEC-01** Inventory authentication modes and define separate credentials/token types for dashboard user sessions, project API keys, playback grants, internal service identity, and webhook signing. Document claims, scopes, expiry, issuer/audience, rotation, and revocation.
- [ ] **SEC-03 · P0 · S · depends: SEC-02** Finish and verify the JWT key externalization work in `plans/p0/1.md`; confirm a clean deploy uses fresh secrets, wrong issuer/audience/key fails, and no fallback accepts the compromised key.
- [ ] **SEC-04 · P0 · M · depends: SEC-02** Close the `/watch` authorization bypass: require the intended playback grant, derive asset/media binding from verified claims, overwrite client identity headers, and reject token/media/tenant mismatch.
- [ ] **SEC-05 · P0 · L · depends: SEC-02** Implement tenant/project scoping in all media/asset get/list/update/delete/token operations and AI queries. Derive tenant from authenticated gateway context; reject client-provided tenant identifiers. Add tests for both reads and writes.
- [ ] **SEC-06 · P0 · M · depends: SEC-05** Add authorization policy tests for API keys (scopes, project/environment boundaries, revoked keys, expiry), organization membership, role boundaries, and admin-only operations.
- [ ] **SEC-07 · P0 · M · depends: SEC-04** Secure upload grants and playback delivery: private buckets, object/prefix-scoped uploads, bounded expiry/content constraints, non-public keys, CDN origin restrictions, correct CORS, key delivery not dependent on unmodifiable HLS player headers.
- [ ] **SEC-08 · P0 · M · depends: SEC-01** Audit all Compose/env/default secrets and secret-bearing `toString`, exception, and URL logs. Ensure logs redact credentials, webhook secrets, tokens, signed URLs, media content, transcripts, and encryption keys.
- [ ] **SEC-09 · P1 · M · depends: SEC-02** Add API-key create/list/revoke/rotate UX/API. Store only a one-way hash of API secrets where practical; show the plaintext secret once; record last-used time and key metadata.
- [ ] **SEC-10 · P1 · M · depends: SEC-05** Define data lifecycle controls: tenant export, deletion request, retention/expiry, object cleanup, derived transcript/embedding deletion, and audit log of privileged access.
- [ ] **SEC-11 · P1 · S · depends: SEC-04** Replace permissive substring/open-route matching with exact method+path matchers; add tests for lookalike URLs and method variations.
- [ ] **SEC-12 · P1 · S · depends: SEC-05** Threat-model public API, RTMP publish path, upload URLs, webhook SSRF, tenant context propagation, event poison messages, and admin actions. Maintain a short abuse-case checklist for PR review.

**Must pass before an external alpha:** forged token rejected; missing playback grant rejected; tenant A cannot enumerate/read/change/delete tenant B media; AI search cannot return another tenant’s transcript; direct object/CDN access is denied without a valid grant; credentials absent from logs.

---

## 6. Phase 2 — Reliable VOD vertical slice

**Exit gate:** upload → processing → ready/failed → secure playback works from a clean deployment, including retries and failure reporting. Use `plans/to-fix.md` P0-6 through P0-10 and P1 items as a revalidated checklist.

- [ ] **VOD-01 · P0 · M · depends: BASE-01** Write the authoritative VOD lifecycle/state machine (created, upload initiated/uploading/finalizing, uploaded, moderating, processing, ready, blocked/review, failed, deleting/deleted). Define valid transitions and terminal/retry semantics.
- [ ] **VOD-02 · P0 · M · depends: VOD-01** Make multipart upload start/chunk/pause/resume/finalize idempotent; set and validate upload state correctly; complete S3 multipart before recording completion; recover safely after timeout/retry.
- [ ] **VOD-03 · P0 · M · depends: VOD-01** Add idempotency to media creation/finalization and job publication; use a transactional outbox (or documented equivalent) so DB state and queue/event publication cannot silently diverge.
- [ ] **VOD-04 · P0 · M · depends: VOD-03** Fix transcode execution semantics: observe async failures, do not treat any successful rendition as full success, emit typed terminal failure, preserve cause/retryability, and update media to `FAILED` rather than leaving it processing forever.
- [ ] **VOD-05 · P0 · M · depends: VOD-04** Ensure playlist generation waits for segment persistence/completion evidence; validate expected segments/variants; reject empty or incomplete playlists rather than reporting `READY`.
- [ ] **VOD-06 · P0 · M · depends: VOD-03** Add bounded retries, exponential backoff/jitter where appropriate, DLQs/dead-letter topics, poison-message handling, replay tooling, and idempotent consumers for RabbitMQ/Kafka.
- [ ] **VOD-07 · P0 · M · depends: SEC-07, VOD-05** Fix configurable public playlist/key URLs and secure HLS AES key delivery. Test with an ordinary external HLS player/client, not localhost-only assumptions.
- [ ] **VOD-08 · P1 · M · depends: VOD-01** Implement explicit moderation states/policy: allowed → processing; flagged → non-playable pending review or configured policy; rejected → blocked. Do not publish flagged media as ready by accident.
- [ ] **VOD-09 · P1 · M · depends: VOD-08** Ensure moderation-enabled upload has a healthy worker, bounded timeout/failure route, visible status, and an explicit fail-open/fail-closed decision per customer policy. Default to fail-closed for required safety policy.
- [ ] **VOD-10 · P1 · S · depends: VOD-01** Fix unknown-ID behavior, pagination metadata, thumbnail completion/persistence, safe filename/extension parsing, upload cleanup, and start/seek parameter behavior.
- [ ] **VOD-11 · P1 · M · depends: VOD-05, SEC-07** Add end-to-end test: create media → upload a known test asset → finalize → observe progress → verify HLS variants/segments → fetch through authorized delivery → verify unauthorized fetch fails.
- [ ] **VOD-12 · P1 · M · depends: VOD-04, VOD-11** Add failure-injection integration tests for missing source, failed FFmpeg/rendition, broker outage, S3 outage, duplicate finish, delayed segment consumer, and worker restart; assert recoverable or terminal customer-visible state.
- [ ] **VOD-13 · P1 · S · depends: VOD-11** Add media status polling contract and processing progress model; document which states are terminal and expected latency is an estimate, not a guarantee.
- [ ] **VOD-14 · P1 · S · depends: VOD-11** Establish supported codec/container limits and validate uploads before expensive processing; reject unsupported media with actionable errors.

---

## 7. Phase 3 — Control plane, onboarding, projects, and provisioning

**Exit gate:** a new customer can self-serve into a healthy, isolated project and recover from provisioning failures; teardown is safe and observable.

- [ ] **CP-01 · P0 · M · depends: PRD-03, SEC-05** Add first-class `Project` (and environment if needed) model linked to organization; migrate existing org/media/key relationships without breaking current development flows.
- [ ] **CP-02 · P0 · M · depends: CP-01, SEC-09** Define the public onboarding state machine: `PENDING_VERIFICATION → PROVISIONING → ACTIVE` or `PROVISIONING_FAILED`; include suspend, deleting, deleted. Make each transition auditable and idempotent.
- [ ] **CP-03 · P0 · M · depends: CP-02** Implement a provisioning job/orchestrator with durable state, retry policy, idempotency key, timeout, compensation/cleanup, and operator-visible failure reason.
- [ ] **CP-04 · P0 · M · depends: CP-03** MVP provisioner assigns a project to shared regional data plane and creates only project-scoped data/config: API credentials, storage namespace/prefix policy, routing/config entry, default quotas/features, webhook config, and health verification.
- [ ] **CP-05 · P0 · M · depends: CP-04** Do not mark project active until end-to-end readiness checks pass. If provisioning partially fails, retry safely and remove/disable partial resources without deleting another tenant’s resources.
- [ ] **CP-06 · P1 · M · depends: CP-02** Add email verification/password reset/session revocation and organization membership/invite flow at the level required for external pilots; add rate limits and abuse protection.
- [ ] **CP-07 · P1 · M · depends: CP-04** Create minimal developer dashboard/CLI onboarding path: create project, show one-time API secret, rotate/revoke keys, see provisioning status, and link to docs/sample request.
- [ ] **CP-08 · P1 · M · depends: CP-04** Define usage quotas per project (storage, minutes processed, concurrent jobs, live streams, AI requests, API rate); enforce server-side before accepting billable work.
- [ ] **CP-09 · P1 · M · depends: CP-08** Record usage from authoritative events/jobs with deduplication and correction support; provide per-project usage endpoint and admin reconciliation report.
- [ ] **CP-10 · P1 · S · depends: CP-02** Implement customer suspend/reactivate/delete workflows; revoke keys immediately, stop new work, define in-flight job policy, and schedule data retention cleanup.
- [ ] **CP-11 · P2 · L · depends: CP-04, CP-08** Add dedicated data-plane profile for customers requiring physical isolation. Define target deployment unit and tenant-to-plane routing; do not fork code or public APIs.
- [ ] **CP-12 · P2 · M · depends: CP-11** Provision and tear down dedicated plane through IaC with isolated credentials/network/storage and bounded spend guardrails. Validate deletion is scoped and leaves an audit trail.

**Provisioner design choices to document before CP-03:** shared vs dedicated isolation guarantees; cold-start SLO; cloud API permissions; resource naming/tagging; region placement; state source of truth; retry/compensation model; teardown retention; maximum tenant creation rate; per-project cost ceiling.

---

## 8. Phase 4 — Webhooks, events, and integration contract

**Exit gate:** customers can subscribe to versioned events, verify signatures, safely retry, inspect failures, and replay events without data leakage.

- [ ] **EVT-01 · P0 · S · depends: PRD-05** Publish v1 event catalog and schemas: media upload/processing/ready/failed/blocked, live started/ended/converted (if live ships), captions/transcription ready, AI artifact ready. Define stable event IDs, schema version, timestamps, resource IDs, project ID, and minimal payload.
- [ ] **EVT-02 · P0 · M · depends: EVT-01** Make event creation durable relative to state changes using outbox or equivalent; publish from a canonical source and ensure consumers can safely process duplicates/out-of-order deliveries.
- [ ] **EVT-03 · P0 · M · depends: SEC-12** Harden webhook URL registration/delivery against SSRF: block private/loopback/link-local/metadata IPs, re-resolve and validate redirects/DNS, allow only approved protocols/ports, and defend against DNS rebinding. Include an explicit policy for customer-owned internal endpoints.
- [ ] **EVT-04 · P0 · M · depends: EVT-01, SEC-02** Sign each delivery with a per-endpoint secret and timestamp; document raw-body verification, replay window, secret rotation, and key reveal-once behavior.
- [ ] **EVT-05 · P0 · M · depends: EVT-02** Implement bounded delivery retries with backoff/jitter, per-endpoint concurrency/rate limits, timeout, response classification, delivery attempt records, DLQ, and no unbounded retry loops.
- [ ] **EVT-06 · P1 · M · depends: EVT-05** Add endpoint pause/resume, test event, delivery attempt history, redacted request/response preview, and manual replay from dashboard/API with authorization and audit logging.
- [ ] **EVT-07 · P1 · S · depends: EVT-01** Add SDK webhook signature verification helper and example, event payload types, retry/idempotency guidance, and local webhook testing instructions.
- [ ] **EVT-08 · P1 · M · depends: CP-01, EVT-02** Scope endpoint subscriptions and delivery queries to project; prove cross-project webhook configuration and event retrieval are rejected.
- [ ] **EVT-09 · P1 · S · depends: EVT-01** Add contract tests that serialize/deserialize every public event schema and validate examples against versioned docs.
- [ ] **EVT-10 · P2 · M · depends: EVT-05** Add endpoint health scoring and automatic temporary circuit breaking with a visible recovery process; do not silently permanently disable customer endpoints.

---

## 9. Phase 5 — Public API, SDK, developer experience

**Exit gate:** a developer can integrate from docs and SDK without reverse-engineering source or calling private service routes.

- [ ] **DX-01 · P0 · M · depends: PRD-05, SEC-05** Publish OpenAPI for every public route, with request/response examples, auth requirements, error codes, pagination, idempotency, rate limit headers, and deprecation/version policy.
- [ ] **DX-02 · P0 · M · depends: VOD-11** Define and normalize public error envelope (`code`, safe message, requestId, retryable, field errors); do not return stack traces or internal hostnames.
- [ ] **DX-03 · P1 · M · depends: DX-01, VOD-11** Fix and contract-test the JavaScript/TypeScript SDK against the actual public HTTP method/path and query semantics (including known upload verb, pagination, and response-shape mismatches).
- [ ] **DX-04 · P1 · M · depends: DX-03** Add typed SDK methods for project/auth, media create/upload/finalize/status/list/delete, watch/playback, webhook management, and AI endpoints that are in launch scope.
- [ ] **DX-05 · P1 · S · depends: DX-04** Publish package versioning, changelog, typed examples, retry helpers, request ID access, timeout/abort support, and a compatibility test against a mock/public contract.
- [ ] **DX-06 · P1 · M · depends: DX-01** Create a quickstart from signup → API key → upload → poll → watch → webhook verification, plus runnable sample app and short troubleshooting guide.
- [ ] **DX-07 · P1 · S · depends: DX-06** Add stable sandbox/test project option and tiny synthetic media fixtures (licensed/owned), so customers and CI can validate without real content or paid workloads.
- [ ] **DX-08 · P2 · S · depends: DX-01** Add explicit API rate limits and documented `429`/`Retry-After`; choose higher limits by plan and ensure limits are tenant-scoped, not only IP-scoped.

---

## 10. Phase 6 — Live streaming reliability (gated beta unless selected for MVP)

**Exit gate:** publish → authenticate → live HLS → moderation response (if enabled) → clean stop → completed recording playback works across reconnects and restarts.

- [ ] **LIVE-01 · P0 · M · depends: SEC-04, PRD-04** Define live lifecycle and SLOs: publish auth, stream key rotation, reconnect window, latency target, recording behavior, maximum concurrent streams, and terminal states.
- [ ] **LIVE-02 · P0 · M · depends: LIVE-01** Authenticate publisher before accepting RTMP publish; reject invalid/missing key and terminate stream if backend start fails.
- [ ] **LIVE-03 · P0 · M · depends: LIVE-02** Make start/reconnect idempotent per stream/session; prevent a reconnect from creating orphan assets or replacing a valid recording asset.
- [ ] **LIVE-04 · P0 · M · depends: LIVE-02** Fix authenticated end flow: retain/use internal session credential, retry end if API is temporarily unavailable, clear mapping only after confirmed/queued completion, and make duplicate end harmless.
- [ ] **LIVE-05 · P0 · L · depends: LIVE-01** Fix watcher shutdown/drain and live job retry routing; guarantee final segments are persisted before completion; terminal failure is emitted and visible.
- [ ] **LIVE-06 · P0 · M · depends: LIVE-05** Correct live segment/catch-up queries and URLs; handle empty windows, accurate segment timing, and configured public/CDN hostname (no localhost in deployable playlists).
- [ ] **LIVE-07 · P0 · M · depends: SEC-07, LIVE-06** Verify live HLS encryption/key delivery matches declared security policy and works in standard players.
- [ ] **LIVE-08 · P0 · M · depends: LIVE-04, LIVE-05** Define and implement final state: ended stream recording transitions to watchable VOD/recorded status, correct asset/media type, complete playlist, and stable playback response.
- [ ] **LIVE-09 · P1 · M · depends: LIVE-01, EVT-01** Wire live moderation end-to-end only if moderation is a launch promise: start job, sample/process frames, publish result, block active publisher, persist block, reject reconnect after RTMP service restart.
- [ ] **LIVE-10 · P1 · M · depends: LIVE-09** Add live moderation policy and operator override/appeal path; ensure uncertain/failed moderation has a documented fail-open/closed behavior and customer event.
- [ ] **LIVE-11 · P1 · L · depends: LIVE-08** Add full RTMP integration test (publish, reconnect, variants, viewer playlist, moderation block, stop, final segment drain, recorded VOD watch, restart recovery).
- [ ] **LIVE-12 · P2 · M · depends: LIVE-11** Benchmark concurrent streams, segment latency, memory/CPU, and egress; load-test with realistic publishers/viewers and define safe autoscaling capacity.

---

## 11. Phase 7 — AI features that are safe and sellable

**Exit gate:** a launch AI capability is asynchronous, reproducible, tenant-isolated, quota-controlled, explainable enough for product use, and cannot hold playback hostage. Existing work is described in `plans/todo.md`; reconcile before duplicating tasks.

- [ ] **AI-01 · P0 · M · depends: SEC-05, EVT-01** Define AI data-flow and privacy policy: what content leaves the platform, model/provider, retention, opt-in, region, PII concerns, and per-project feature flags. Keep AI disabled until configured and consented.
- [ ] **AI-02 · P0 · M · depends: SEC-05** Add tenant/project metadata to transcript ingestion and embeddings; use database-level filters/policies so tenant isolation is enforced in retrieval, not just by prompt or request-body checks.
- [ ] **AI-03 · P0 · M · depends: VOD-11, AI-02** Make transcript/index jobs idempotent and retryable; preserve timestamps/asset IDs/model versions; route exhausted failures to DLQ and expose indexing status.
- [ ] **AI-04 · P1 · M · depends: AI-02, AI-03** Choose a production embedding provider/deployment with configurable endpoint/model/dimensions and readiness checks. Remove reliance on a developer-only host service; document re-index migration when embedding dimensions change.
- [ ] **AI-05 · P1 · M · depends: AI-02** Implement org/project-scoped “chat with this video”/search API with result citations and timestamps, relevance threshold, maximum context/results, prompt-injection-aware source boundaries, and no-context abstention.
- [ ] **AI-06 · P1 · M · depends: AI-05** Add per-project request/token/minute quotas, rate limit, concurrency control, model/provider accounting, usage tracking, cache/deduplication, and clear `429`/quota-exceeded API behavior.
- [ ] **AI-07 · P1 · S · depends: AI-05, EVT-01** Emit versioned transcription/indexing/AI-ready/failure events and webhooks with stable identifiers, no transcript text by default, and explicit artifact URLs/authorization.
- [ ] **AI-08 · P1 · M · depends: AI-03, AI-05** Add golden-set quality tests: timestamp/citation correctness, answer relevance, empty transcript, noisy transcript, repeated ingestion, tenant boundary, and prompt-injection attempt. Set release thresholds.
- [ ] **AI-09 · P1 · M · depends: VOD-11** Decide captions as core accessibility/AI artifact: ensure speechless media completes with explicit `no_speech`, caption errors are visible but do not block playback, artifacts use correct content types, and media status can be refreshed/webhooked.
- [ ] **AI-10 · P1 · M · depends: EVT-01, LIVE-11** Fix live moderation only when live is in release scope; verify actual segment/frame processing, block event consumer, and active session termination (see LIVE-09).
- [ ] **AI-11 · P2 · M · depends: AI-05, AI-06** Add automatic metadata/chapters/thumbnails as asynchronous derived artifacts with versioning and human override; AI output never becomes source of truth.
- [ ] **AI-12 · P2 · L · depends: AI-08** Add highlight/clip generation only after cost controls and acceptance-quality criteria are agreed; use normal media pipeline for produced clips.
- [ ] **AI-13 · P3 · L · depends: AI-06** Add live transcription/captions, translation/dubbing, recommendations, content-aware encoding only when customer evidence and unit economics justify them.

---

## 12. Phase 8 — Production engineering, deployment, and operational readiness

**Exit gate:** a tagged release is reproducibly built, migrated, deployed, observed, rolled back safely, and can be operated on-call without direct DB/host improvisation.

- [ ] **OPS-01 · P0 · M · depends: BASE-01** Add CI for all services (root Maven reactor plus explicit non-reactor modules, Python tests/lint/type checks, Node SDK/RTMP checks); fail on build/test errors, formatting, vulnerable dependency policy, and secret scan.
- [ ] **OPS-02 · P0 · M · depends: OPS-01** Add PR checks for migration validation, API/event contract tests, container build, image vulnerability scan, and license review appropriate for launch dependencies.
- [ ] **OPS-03 · P0 · M · depends: OPS-01** Publish immutable container images by commit/tag; use least-privilege runtime users, pinned base images, minimal production images, SBOM, and no development tools/secrets in image layers.
- [ ] **OPS-04 · P0 · M · depends: OPS-03** Replace ad hoc production Compose assumptions with a documented deployment target and IaC (network, private DB/brokers, object buckets, CDN, secrets, DNS/TLS, firewall, IAM, backups). Compose remains local/dev, not the production HA plan.
- [ ] **OPS-05 · P0 · M · depends: OPS-04** Add environment separation (dev/staging/prod), secret manager integration, key rotation procedures, cloud IAM per service, and separate buckets/DB credentials/accounts where practical.
- [ ] **OPS-06 · P0 · M · depends: OPS-04** Add versioned Flyway/Liquibase/database migrations for every service; eliminate production `ddl-auto=update`; document expand → migrate → contract rollout and rollback limitations.
- [ ] **OPS-07 · P0 · M · depends: OPS-04** Add CI/CD stages: build → unit/contract/integration tests → image scan → staging deploy → smoke/e2e → manual production approval → canary/rolling rollout → post-deploy verification.
- [ ] **OPS-08 · P0 · M · depends: OPS-07** Define rollback/roll-forward strategy for app, event schemas, and DB. Ensure old/new versions can coexist during deploy; use feature flags for risky features.
- [ ] **OPS-09 · P0 · M · depends: OPS-04** Define backup/restore and disaster-recovery objectives (RPO/RTO); back up DB/config; prove restore in staging; define object-store versioning/lifecycle and key backup protections.
- [ ] **OPS-10 · P1 · M · depends: OPS-04** Add liveness/readiness/startup probes, dependency degradation rules, graceful shutdown/worker drain, resource requests/limits, autoscaling and queue-depth policies. Avoid restart loops that hide bad config.
- [ ] **OPS-11 · P1 · M · depends: OPS-07** Add structured JSON logs with request/trace/job/event IDs; centralize with retention and access controls. Never log raw media, secrets, signed URLs, webhook payload secrets, or full transcripts.
- [ ] **OPS-12 · P1 · M · depends: OPS-11** Add distributed trace correlation across gateway → service → queue → worker → event/webhook; propagate trace and tenant-safe correlation IDs in message metadata.
- [ ] **OPS-13 · P1 · M · depends: OPS-11** Define SLI/SLO dashboards and alerting: API availability/latency/error rate, upload completion, VOD processing time/failure, live start latency/segment lag, queue age/depth/DLQ, webhook success, DB/broker health, CDN errors.
- [ ] **OPS-14 · P1 · M · depends: OPS-13** Add alert routing, severity, runbooks, incident timeline, customer communication template, and incident postmortem process. Test at least one simulated outage.
- [ ] **OPS-15 · P1 · M · depends: CP-08, OPS-13** Add cost/usage dashboards by project/region/feature: storage, ingest/transcode CPU/GPU, AI model cost, CDN egress, broker/DB capacity. Set budget alerts and kill switches.
- [ ] **OPS-16 · P1 · M · depends: SEC-10, OPS-09** Document and rehearse customer data export/deletion, key compromise response, webhook abuse response, tenant-isolation incident response, and restore from backup.
- [ ] **OPS-17 · P1 · S · depends: OPS-04** Add environment validation/startup checks for required URLs, secrets, bucket permissions, public URL correctness, broker topics/queues, DB migrations, and missing production-only values.
- [ ] **OPS-18 · P2 · M · depends: OPS-10, CP-04** Add autoscaling/scale-to-zero only where queue-drain/cold-start/availability objectives allow; measure idle baseline and wake-up time before promising “no idle infra cost.”
- [ ] **OPS-19 · P2 · M · depends: OPS-04** Remove privileged container/Docker socket access and unused host mounts; segment networks so brokers/databases/admin UIs are not public.

---

## 13. Phase 9 — Commercial pilot and launch gate

**Exit gate:** at least one external pilot integrates successfully, support can diagnose issues, and costs are understood well enough not to lose money on each workload.

- [ ] **LAUNCH-01 · P0 · S · depends: PRD-01, CP-08** Define pricing dimensions and a conservative pilot allowance: storage, processed minutes, live hours/concurrency, AI tokens/requests, CDN egress, retention. Do not market unlimited usage before metering is trusted.
- [ ] **LAUNCH-02 · P0 · M · depends: SEC-05, VOD-11, EVT-05, OPS-13** Run a security launch review and demonstrate all release-gate tests; triage every P0/P1 as fixed, accepted with owner/expiry, or feature disabled.
- [ ] **LAUNCH-03 · P0 · M · depends: OPS-07, OPS-09, OPS-13** Deploy staging and production from a tagged commit; complete smoke test, restore test, key rotation test, and rollback/roll-forward rehearsal.
- [ ] **LAUNCH-04 · P1 · M · depends: DX-06, LAUNCH-03** Run a pilot with 1–3 design partners. Record time-to-first-playback, API integration friction, processing success/latency, support questions, and actual unit costs.
- [ ] **LAUNCH-05 · P1 · M · depends: LAUNCH-04** Set v1 numeric SLOs and error budgets from measured pilot data rather than guessing; publish service status/maintenance expectations.
- [ ] **LAUNCH-06 · P1 · S · depends: LAUNCH-04** Add support intake, status page/incident notices, escalation owner, data retention/terms/privacy documents, and an abuse/reporting channel.
- [ ] **LAUNCH-07 · P1 · S · depends: LAUNCH-04** Prioritize fixes from customer evidence; do not add new AI feature scope until VOD reliability, isolation, webhooks, developer docs, and margins are acceptable.
- [ ] **LAUNCH-08 · P2 · M · depends: LAUNCH-05** Make public signup available only after fraud controls, quota enforcement, billing/credit limits, abuse monitoring, and automated cleanup are tested.

---

## 14. Cross-project done standards

Use these as PR acceptance criteria in addition to each task’s specific checklist:

- [ ] The behavior is covered by the narrowest practical unit/contract test and, for customer-critical flows, an integration/e2e test.
- [ ] Tenant/project scope is enforced at the data access boundary and tested with two tenants/projects.
- [ ] Retry behavior is bounded and idempotent; duplicate and out-of-order messages are tested where relevant.
- [ ] Public APIs/events have documented stable contracts and safe errors; no internal exception detail leaks.
- [ ] New DB changes have migrations and rollback/compatibility notes; schema changes are not relying on Hibernate auto-update in production.
- [ ] Logs/metrics/traces have useful correlation IDs and do not contain secrets or customer content.
- [ ] Feature flags and failure behavior are defined for dependent services/providers.
- [ ] Security review considers authorization, input validation, SSRF, resource exhaustion, tenant leaks, secret handling, and data retention.
- [ ] Documentation includes how to configure, test, deploy, monitor, and recover the change.
- [ ] Agent-generated code has a human review of contracts, migration safety, auth boundaries, and tests before merge.

---

## 15. Suggested critical path and parallel tracks

### Critical path — do these in order

1. **Phase 0:** product scope + code/working-tree baseline.
2. **Phase 1:** credential hygiene and tenant-isolation gates.
3. **Phase 2:** reliable VOD state machine and end-to-end playback.
4. **Phase 4/5:** durable webhooks + stable API/SDK/docs.
5. **Phase 3:** project onboarding/provisioning and quotas (the self-serve product loop).
6. **Phase 8:** staging/production pipeline, observability, restore, and support readiness.
7. **Phase 7:** only the AI feature promised for pilot; validate costs and isolation.
8. **Phase 6:** live beta unless customer validation says live is essential to the very first pilot.
9. **Phase 9:** design partner pilot, measured SLOs, pricing, and public launch decision.

### Safe-to-parallelize after interfaces are agreed

- API docs/SDK contract tests can run alongside isolated worker reliability fixes.
- Webhook signing/docs and CI/static analysis can progress while VOD code is being stabilized.
- Deployment/IaC groundwork can start after the target runtime/cloud and tenancy model are decided.
- AI quality/privacy design can proceed while the core VOD lifecycle is fixed; do not deploy paid AI before tenancy/quota gates.
- Live-specific work can be isolated from VOD if event and media lifecycle contracts are frozen first.

### Do not parallelize yet

- Changes to the same `Media` lifecycle/schema across workers/listeners without an agreed migration/event contract.
- Provisioner + tenant schema + API key changes before project/organization ownership semantics are settled.
- Multiple agents editing one Kafka/RabbitMQ event contract simultaneously.
- “Refactor into microservices” or broad framework upgrades during the launch-critical correctness/security pass.

---

## 16. Explicitly defer (unless a design partner requires it)

- A separate full set of stateful infrastructure for every free/idle customer.
- Kubernetes/service-mesh/microservice split solely for architectural aesthetics.
- Multi-region active-active, custom per-customer domains, and dedicated networks before there is demand.
- Advanced recommendation systems before playback telemetry has enough data.
- Auto-clipping, dubbing, complex personalization, and model training before AI usage economics and quality are measured.
- A self-service billing system before metering/quotas are trustworthy; pilot can use manual invoicing/credits.
- Public, unlimited signup before abuse controls and spend caps.

---

## 17. Existing repository documents to keep aligned

- `plans/to-fix.md` — revalidate known issues against current code and close them with test evidence; do not keep stale audit status.
- `plans/todo.md` — AI feature detail; this roadmap sets its product/security dependencies and release ordering.
- `plans/transcription.md` — caption design detail; reconcile its current implementation and acceptance tests before treating captions complete.
- `docs/architecture.md`, `docs/vod-flow.md`, `docs/live-flow.md` — update target/runtime diagrams as the actual implementation changes.
- `Readme.md` — replace development/demo setup guidance with product quickstart and clear alpha/production support status before external onboarding.

---

## 18. First execution batch (recommended)

Start with a small, high-signal batch rather than asking agents to “productionize everything”:

1. **BASE-02:** reconcile the existing P0 bug register with the actual current working tree and recent changes.
2. **SEC-01:** secret/key audit and rotation plan (read-only audit first; rotate/revoke only with deployment coordination).
3. **SEC-04 + SEC-05:** authorization and cross-tenant test matrix, then close the highest-risk gaps.
4. **VOD-01 + VOD-04 + VOD-05:** agree on state transitions and make one upload reliably reach either `READY` or `FAILED`.
5. **VOD-11:** make the complete VOD test the definition of a working release.
6. **EVT-01 + EVT-02 + EVT-04 + EVT-05:** freeze durable, signed webhook contract and delivery/replay semantics.
7. **OPS-01 + OPS-06 + OPS-11:** build/test every service, migrate schemas explicitly, and establish safe diagnostics.

For each batch, create an issue/PR per task ID, record the test command and evidence, and update this plan’s checkbox only after review. Keep release scope limited until the P0 gates are green.
