# Development and Deployment Plan

This is a practical engineering checklist for making the video services safer to change, reliable to run, and deployable in production. Work through the sections in order unless a task is explicitly marked optional. Keep the task IDs when moving items into GitHub, Linear, or Notion.

**Status:** `[ ]` not started · `[~]` in progress · `[x]` done · `[!]` blocked/deferred  
**Rule:** mark a task done only after its tests or deployment checks pass.

## Target setup

- **Control plane:** user login, organizations/projects, API keys, permissions, webhooks, quotas, and provisioning.
- **Video services:** upload, storage, transcoding, moderation, captions/AI, live ingest, and playback.
- Start with shared services and strict organization/project isolation. Do not create a complete private stack for every customer.
- Add worker capacity when queues need it, and scale workers down when idle where startup time allows. Keep databases, brokers, and other persistent services running unless their recovery and startup behavior have been proven.
- Do not trust tenant IDs supplied by API clients. Derive them from verified credentials and pass trusted identity between services.
- Keep storage private. Use short-lived upload and playback access grants.

## 1. Make development repeatable

**Done when:** a developer can build and run the relevant services from a clean checkout using documented commands.

- [ ] **DEV-01** List every service, its purpose, port, build/test command, required environment variables, and external dependencies. Start from `docker-compose.yml` and the service folders; document the result in `docs/`.
- [ ] **DEV-02** Check the current working tree and reconcile `plans/to-fix.md`, `plans/todo.md`, and existing changes before editing. Preserve any in-progress work.
- [ ] **DEV-03** Make local setup work from a clean clone. Add safe example environment files; do not put real credentials in the repository.
- [ ] **DEV-04** Verify the Compose configuration and document how to start, stop, inspect logs, and reset local development data.
- [ ] **DEV-05** Document how to run unit, integration, and end-to-end tests for each language/service. Add a small test media file that the project is allowed to distribute.
- [ ] **DEV-06** Document service-to-service calls, queues/topics, databases, object storage, and trust boundaries in `docs/architecture.md`.

## 2. Close security and tenant-isolation gaps

**Done when:** unauthorized users cannot access another project’s data, playback, or stored files, and secrets do not leak into code or logs.

- [ ] **SEC-01** Scan tracked files and git history for keys, passwords, tokens, and private credentials. Rotate any real or previously committed secret; add secret scanning to CI.
- [ ] **SEC-02** Document the different credentials used for dashboard sessions, project API keys, playback, internal services, and webhook signatures. Define their scope, expiry, rotation, and revocation.
- [ ] **SEC-03** Finish external JWT key configuration in `plans/p0/1.md`. Test that a wrong key, issuer, or audience is rejected and that no old-key fallback remains.
- [ ] **SEC-04** Fix `/watch` authorization. Require a valid playback grant bound to the requested media and project; reject missing or mismatched grants.
- [ ] **SEC-05** Enforce organization/project scope on media and asset reads, lists, changes, deletes, playback grants, and AI queries. Get tenant identity from verified authentication, not request fields or untrusted headers.
- [ ] **SEC-06** Add tests proving project A cannot list, read, update, delete, or play project B’s media. Include revoked/expired keys and role restrictions.
- [ ] **SEC-07** Make buckets private. Restrict upload grants to the intended object and time window; protect playback and encryption keys; verify CDN origin access and CORS.
- [ ] **SEC-08** Remove default and hard-coded secrets. Redact credentials, tokens, signed URLs, webhook secrets, and customer content from logs and exception messages.
- [ ] **SEC-09** Replace permissive public-route matching with exact HTTP method and path rules; test similar-looking paths and unsupported methods.
- [ ] **SEC-10** Define and test how customer data, transcripts, embeddings, and stored objects are exported, retained, and deleted.

## 3. Make VOD upload and playback reliable

**Done when:** a test video can be uploaded, processed, and played securely; failures are visible and recoverable.

- [ ] **VOD-01** Define the media states and allowed transitions: created, uploading, uploaded, processing, ready, blocked, failed, deleting, and deleted. Document retry and terminal-failure behavior.
- [ ] **VOD-02** Make upload start, chunk upload, resume, and finalize safe to retry. Complete object-store multipart uploads before recording them as complete.
- [ ] **VOD-03** Make media creation and job publication idempotent. Ensure a database update cannot succeed while its required queue/event message is silently lost; use an outbox or an equivalent reliable pattern.
- [ ] **VOD-04** Make transcode workers report real success or failure. Do not mark media ready when required renditions fail; save a useful, safe failure reason.
- [ ] **VOD-05** Mark media ready only after expected playlists and segments exist and pass validation.
- [ ] **VOD-06** Add bounded retries, dead-letter handling, and a documented way to inspect and replay failed jobs. Make queue consumers safe against duplicate messages.
- [ ] **VOD-07** Configure playlist, segment, and key URLs for the deployed environment. Verify protected playback in a standard external HLS player.
- [ ] **VOD-08** Define moderation outcomes. Flagged or rejected media must not become playable unless the configured policy allows it.
- [ ] **VOD-09** Validate media size, duration, container, and codec before expensive processing. Return errors developers can act on.
- [ ] **VOD-10** Add an end-to-end test: create media → upload fixture → finalize → wait for status → verify playlist and segments → play with authorization → confirm unauthorized playback fails.
- [ ] **VOD-11** Add failure tests for missing input, FFmpeg failure, database/broker/object-store outage, duplicate finalize, delayed segments, and worker restart. Each case must recover or show a terminal failure.
- [ ] **VOD-12** Fix and test pagination, unknown IDs, thumbnails, upload cleanup, filenames, and playback start/seek parameters.

## 4. Add project ownership and safe provisioning

**Done when:** a project gets isolated configuration on the shared video platform, and partial failures can be retried or cleaned up safely.

- [ ] **CP-01** Add or confirm a first-class project model linked to an organization. Decide how existing organization, media, and API-key records map to projects; write a safe migration.
- [ ] **CP-02** Add explicit project states such as `PROVISIONING`, `ACTIVE`, `PROVISIONING_FAILED`, `SUSPENDED`, and `DELETING`.
- [ ] **CP-03** Implement provisioning as a durable, idempotent background workflow with retries, timeouts, useful failure details, and cleanup of partially-created resources.
- [ ] **CP-04** For the shared data plane, provision only project-level settings: credentials, storage namespace/prefix, routing/config, limits, and enabled features. Do not provision a database or broker per project.
- [ ] **CP-05** Mark a project active only after its credentials, storage access, configuration, event delivery, and health checks succeed.
- [ ] **CP-06** Add project API-key create, list, revoke, and rotate flows. Show a secret only when created and store a one-way hash where practical.
- [ ] **CP-07** Implement suspend and delete behavior: revoke credentials, stop new work, define what happens to running jobs, and schedule data cleanup.
- [ ] **CP-08** Enforce project limits before accepting work, including storage, processing jobs, live streams, and AI requests where enabled.
- [ ] **CP-09** Record usage from reliable job/events with duplicate protection. Add a project usage view and an operator check for correcting records.
- [ ] **CP-10** Keep dedicated per-customer deployments out of the initial path. If needed later, provision them through the same API and reusable infrastructure code.

## 5. Make events and webhooks dependable

**Done when:** events survive restarts, are scoped to the right project, and webhook deliveries can be verified, retried, and inspected.

- [ ] **EVT-01** Define versioned event schemas for media processing and failures, and for live/captions/AI only when those features are enabled. Include stable event ID, version, time, and project ID; avoid putting media or transcript contents in events.
- [ ] **EVT-02** Ensure event publication cannot silently get out of sync with database changes. Use an outbox or equivalent and make consumers tolerate duplicate and out-of-order events.
- [ ] **EVT-03** Sign webhook requests with per-endpoint secrets. Document signature verification, timestamp/replay checks, and secret rotation.
- [ ] **EVT-04** Protect webhook delivery from SSRF. Block internal, loopback, link-local, and cloud metadata destinations; validate DNS and redirects; set safe timeouts and allowed protocols/ports.
- [ ] **EVT-05** Add bounded retries, backoff, delivery records, per-endpoint limits, and dead-letter handling. Never retry forever.
- [ ] **EVT-06** Restrict webhook configuration, delivery history, and replay to the owning project. Test that another project cannot inspect or trigger deliveries.
- [ ] **EVT-07** Add tests and examples for each public event schema and webhook signature verification.

## 6. Stabilize the public API and SDK

**Done when:** API calls and SDK methods match, and a developer can follow a tested quickstart without calling internal service routes.

- [ ] **API-01** Publish an OpenAPI definition for public routes, including auth, request/response examples, errors, pagination, and idempotency behavior.
- [ ] **API-02** Standardize safe API errors with an error code, readable message, request ID, retryable flag, and field details where appropriate. Do not return stack traces or internal addresses.
- [ ] **API-03** Compare the JavaScript/TypeScript SDK against the actual API methods, paths, parameters, and response formats. Fix mismatches and add contract tests.
- [ ] **API-04** Add SDK methods for project auth, media upload/finalize/status/list/delete, playback, and webhooks that are actually supported by the deployed API.
- [ ] **API-05** Add a runnable quickstart for API key → upload → processing status → playback → webhook verification. Keep sample credentials and media safe to publish.

## 7. Make live streaming reliable (only if it is being deployed)

**Done when:** an authenticated publisher can start, reconnect, stop, and play a completed recording, including after service restarts.

- [ ] **LIVE-01** Document live session states, publish authentication, reconnect behavior, stream-key rotation, recording behavior, and supported limits.
- [ ] **LIVE-02** Authenticate before accepting RTMP publish. Reject invalid credentials and stop the stream if session setup fails.
- [ ] **LIVE-03** Make start and reconnect safe to retry without creating duplicate sessions or recording assets.
- [ ] **LIVE-04** Make stop/end safe to retry. Keep session state until completion is confirmed or durably queued.
- [ ] **LIVE-05** Drain final segments before completing a recording; report failures and recover jobs after worker restarts.
- [ ] **LIVE-06** Fix live playlist URLs, segment timing, and empty-window handling for the configured public/CDN hostname.
- [ ] **LIVE-07** Verify live playback authorization and encryption in standard HLS players.
- [ ] **LIVE-08** Add an RTMP end-to-end test: publish → play → reconnect → stop → verify final recording → restart relevant service and verify recovery.
- [ ] **LIVE-09** Keep live moderation disabled unless its full processing, blocking, reconnect, and recovery path has been tested.

## 8. Deploy to production safely

**Done when:** a tagged version can be built, tested, deployed to staging and production, monitored, and safely recovered.

- [ ] **DEPLOY-01** Choose and document the production runtime and cloud services for containers, database, queues, private object storage, CDN, DNS/TLS, and secret storage. Keep Docker Compose for local development, not as the production high-availability design.
- [ ] **DEPLOY-02** Add CI for every service: compile/build, unit tests, integration or contract tests where available, lint/type checks, secret scan, and container build. Include modules not covered by the root build.
- [ ] **DEPLOY-03** Build immutable container images tagged with commit/release IDs. Use non-root runtime users, pinned base images, minimal production images, and no secrets in image layers.
- [ ] **DEPLOY-04** Add infrastructure-as-code for networks, service access, databases, queues, buckets, CDN, IAM, DNS/TLS, backups, and monitoring. Keep production resources private unless public access is required.
- [ ] **DEPLOY-05** Separate development, staging, and production credentials and resources. Give each service only the permissions it needs; load secrets from a secret manager.
- [ ] **DEPLOY-06** Add versioned database migrations. Remove production reliance on automatic ORM schema updates. Document compatible expand/migrate/contract steps for each release.
- [ ] **DEPLOY-07** Create a deployment pipeline: build → test → scan → deploy staging → run smoke/end-to-end checks → approve production → deploy gradually → verify health.
- [ ] **DEPLOY-08** Define rollback or roll-forward steps for application images, database changes, and event schemas. Keep old and new versions compatible during rollout where possible.
- [ ] **DEPLOY-09** Add readiness, liveness, startup, and shutdown behavior. Workers must stop taking jobs and finish or safely release active work when shutting down.
- [ ] **DEPLOY-10** Set CPU/memory limits and worker scaling rules. Scale eligible workers from queue depth/age and idle them down only after confirming cold-start and queue-drain behavior.
- [ ] **DEPLOY-11** Add a production startup/configuration check for required URLs, secrets, bucket permissions, queue names, migrations, and public playback URLs. Fail clearly on invalid configuration.
- [ ] **DEPLOY-12** Configure database and configuration backups. Set recovery objectives, document restore steps, and prove a restore in staging. Configure object retention/versioning as required.
- [ ] **DEPLOY-13** Add structured logs and request/job/event IDs. Do not log secrets, signed URLs, raw media, transcripts, or full webhook secrets/payloads.
- [ ] **DEPLOY-14** Add metrics and dashboards for API errors/latency, upload success, processing duration/failures, queue depth/age, worker capacity, webhook delivery, storage, and CDN errors.
- [ ] **DEPLOY-15** Add alerts and short runbooks for failed deployments, stuck queues, database/broker outages, storage/CDN failures, secret exposure, and cross-project access reports.
- [ ] **DEPLOY-16** Track infrastructure and per-project usage so worker, storage, AI, and CDN costs can be measured. Add budget alerts and a way to stop expensive work quickly.

## 9. Optional AI work

Only deploy AI jobs after project isolation, usage limits, and failure handling are in place. AI must not prevent a video from becoming playable.

- [ ] **AI-01** Document what video/transcript data is sent to each model provider, provider retention, region, opt-in, and how to disable the feature.
- [ ] **AI-02** Store project ownership on transcripts and embeddings, and enforce it in database queries as well as API authorization.
- [ ] **AI-03** Make transcription/indexing jobs retryable and idempotent. Expose their status and terminal failures separately from playback status.
- [ ] **AI-04** Add tests for citations/timestamps, empty transcripts, repeated jobs, cross-project isolation, and prompt injection.
- [ ] **AI-05** Enforce per-project AI request and usage limits before calling paid providers.
- [ ] **AI-06** Treat missing speech as a normal result. Caption/transcription failure must be visible but must not block video playback.

## 10. Release checklist

Do not deploy to external users until the applicable checks below pass.

- [ ] **RELEASE-01** CI passes for all services and images are traceable to a commit.
- [ ] **RELEASE-02** Cross-project authorization tests pass for media, playback, webhooks, and any enabled AI data.
- [ ] **RELEASE-03** VOD upload → processing → authorized playback passes against the staging deployment.
- [ ] **RELEASE-04** Failure/retry tests pass for the enabled queue and storage paths; failed work is visible and does not stay stuck indefinitely.
- [ ] **RELEASE-05** Database migration, backup restore, key rotation, and rollback/roll-forward have been exercised in staging.
- [ ] **RELEASE-06** Dashboards, alerts, and runbooks are available to the people operating the deployment.
- [ ] **RELEASE-07** If live is enabled, the full live test in `LIVE-08` passes. Otherwise, keep live routes/workers disabled or clearly marked unsupported.
- [ ] **RELEASE-08** Reconcile `plans/to-fix.md`, `plans/todo.md`, `plans/transcription.md`, `docs/architecture.md`, `docs/vod-flow.md`, `docs/live-flow.md`, and `Readme.md` with what is actually implemented and deployed.

## Suggested implementation order

1. `DEV-01`–`DEV-06`: understand and run the repository.
2. `SEC-01`–`SEC-10`: close credential and tenant-isolation risks.
3. `VOD-01`–`VOD-12`: make upload and playback a reliable vertical slice.
4. `DEPLOY-01`–`DEPLOY-08`: establish CI, infrastructure, migrations, and deployment flow early enough to test real environments.
5. `CP-01`–`CP-09` and `EVT-01`–`EVT-07`: add project ownership, provisioning, and integrations.
6. `API-01`–`API-05`: publish the tested public contract and quickstart.
7. `DEPLOY-09`–`DEPLOY-16` and `RELEASE-01`–`RELEASE-08`: finish operations and verify the release.
8. Add `LIVE-*` and `AI-*` only when the relevant end-to-end and security checks can be supported in deployment.
