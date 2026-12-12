# Customer Admin API

`admin-api` is a separate Spring service for the customer dashboard. The public gateway prefix is `/api/admin`; requests are rewritten to this service. Dashboard operations independently verify the user's signed bearer token. For quick stats, the gateway resolves the current user's organization and forwards a short-lived HMAC-signed organization context; the admin API verifies that assertion against the bearer-token subject. Playback telemetry instead verifies the existing signed delivery token and derives its tenant from trusted media state. Client-supplied `X-USER-ID`, organization IDs, and credential headers are not used as identity.

## Implemented contract

All `/api/admin/v1/**` dashboard requests require an unexpired access JWT signed with `JWT_USER_SECRET`, issuer `vsnt-user`, audience `vsnt-gateway`, and `token_use=access`. Playback telemetry is the exception: it requires a valid `X-ACCESS-TOKEN` signed with `JWT_DELIVERY_SECRET`, issuer `vsnt-asset-onboarding`, and audience `vsnt-delivery`. Refresh tokens use `token_use=refresh` and are rejected by dashboard routes. Responses carry `Cache-Control: no-store`; errors use `{ code, message, requestId, retryable, fieldErrors }`.

| Dashboard operation | Admin API | Owner / authorization |
| --- | --- | --- |
| Read current organization | `GET /api/admin/v1/organization` | User service; organization admin derived from verified bearer token |
| Create organization | `POST /api/admin/v1/organization` | User service; caller becomes the organization admin |
| List API credential metadata | `GET /api/admin/v1/api-credentials` | User service; organization-scoped; never returns secrets |
| Create API credential | `POST /api/admin/v1/api-credentials` | User service; secret is returned once and marked no-store |
| Revoke API credential | `DELETE /api/admin/v1/api-credentials/{accessKey}` | User service; key lookup is scoped to caller's organization |
| Create webhook subscription | `POST /api/admin/v1/webhooks` | Admin API; HTTPS callback URL checked, signing secret returned once |
| List webhook subscriptions | `GET /api/admin/v1/webhooks?page=0&limit=10` | Admin API; organization-scoped, 0-based, maximum page size 100 |
| Read webhook subscription | `GET /api/admin/v1/webhooks/{id}` | Admin API; organization ownership checked |
| Update webhook subscription | `PUT /api/admin/v1/webhooks/{id}` | Admin API; organization ownership checked; signing secret unchanged |
| Delete webhook subscription | `DELETE /api/admin/v1/webhooks/{id}` | Admin API; organization ownership checked |
| Read dashboard quick stats | `GET /api/admin/v1/dashboard/quick-stats` | Gateway resolves organization from verified session; Admin API verifies signed context, PostgreSQL fallback + Redis cache |
| Record playback telemetry | `POST /api/admin/v1/telemetry/playback` | Admin API; verified `X-ACCESS-TOKEN` resolves the media asset and organization; event IDs/session sequences are deduplicated in PostgreSQL |

The quick-stats response currently includes total, processing, ready-to-stream and moderation-blocked media, uploads today (hourly buckets), video storage bytes, and average processing duration. `media-updates` is consumed through a Kafka Streams topology using application/group ID `admin-dashboard-stats`; it filters to processing, review, published and blocked lifecycle events and adjusts the warm Redis status counters by `orgId` and media ID. Moderation block events carry the `MODERATION` block reason, which is also persisted on the media row and used to distinguish moderation failures from manual/other blocks. Cache misses are calculated from `vsnt_assets` using the organization resolved by the gateway; client-provided tenant IDs are never accepted. Cache lifetime defaults to 10 minutes (`DASHBOARD_CACHE_TTL`), bounded by the next reporting-day boundary; the reporting timezone defaults to UTC (`DASHBOARD_TIME_ZONE`). Historical blocked rows with no stored reason are not counted as moderation failures.

Processing duration is measured from the VOD worker's start of the successful FFmpeg attempt to the asset service's READY transition after playlist generation. Queue wait and earlier failed attempts are excluded. Legacy completion events without a worker start timestamp, and already-READY rows without the new timestamps, are excluded from the average rather than estimated from creation/update time. Publishing a READY event invalidates the quick-stats cache so the next read recalculates the average from the persisted timestamps.

Quick stats now also return playback starts and validated watch seconds for today and account lifetime. Reporting-day bounds and configured timezone are included. Send `eventId`, `sessionId`, monotonic `sequence`, `eventType` (`START`, `PROGRESS`, `PAUSE`, `END`), `occurredAt`, `positionSeconds`, `playing`, and optional normalized `deviceClass`, `rendition`, and `throughputBps` to the telemetry endpoint with the current delivery token in `X-ACCESS-TOKEN`. For example:

```json
{
  "eventId": "b4d4a3a5-cf20-4c18-a579-6a4d4fab5201",
  "sessionId": "efbc9191-3a13-4b13-8678-4b3c24f74705",
  "sequence": 1,
  "eventType": "PROGRESS",
  "occurredAt": "2026-12-06T10:30:00Z",
  "positionSeconds": 30,
  "playing": true,
  "deviceClass": "desktop",
  "rendition": "1080p",
  "throughputBps": 4500000
}
```

Playback events are validated by the API and queued to Kafka (`PLAYBACK_TELEMETRY_TOPIC`, default `playback-telemetry`) with the session ID as the message key. The API returns `202` with status `queued` only after Kafka acknowledges the publish; this confirms queueing, not completion of the PostgreSQL write. A background consumer persists events, deduplicates by event ID and session sequence, and invalidates the tenant's dashboard cache after accepted writes. Failed consumer processing is retried and ultimately routed to `<topic>.DLT`; monitor and replay that topic as part of operations. Only intervals up to 30 seconds with plausible forward position movement are counted, and paused, stalled, seek-jump, stale, and out-of-order intervals contribute no watch time. Device class, bandwidth buckets, and selected rendition are player-observed dimensions, not CDN measurements. The client cannot submit an organization or media ID; the service verifies the existing playback delivery JWT and resolves its asset ID to the owning media row before publishing. Configure a replication factor appropriate to the deployment (`PLAYBACK_TELEMETRY_REPLICATION_FACTOR`; local default is 1).

CDN delivery bytes/region and AI-credit totals are returned as `null` until their trusted sources are connected; they are deliberately not inferred from bitrate, duration, client estimates, or successful AI calls. The traffic breakdown identifies `deliverySource: unavailable` and `attributionSource: player-observed`. Bandwidth buckets currently use throughput samples in bits/second: `<1 Mbps`, `1-3 Mbps`, `3-8 Mbps`, and `>=8 Mbps`, version `throughput-bps-v1`; update the bucket version before changing boundaries. The remaining durable CDN ingestion and AI-ledger milestones and production acceptance criteria are in [`docs/dashboard-analytics-implementation-plan.md`](../docs/dashboard-analytics-implementation-plan.md).

Pagination is zero-based and sorted by creation time descending, then ID descending. The admin API forwards only the bearer token and a validated request ID to owning services; it never forwards caller-supplied identity or tenant headers. Webhook management calls use the private user-service address, while other user-owned operations use the gateway. It performs no automatic retries, particularly for credential creation.

## Security and operational decisions

- The admin service and user service are not published as host ports in Compose. The gateway verifies the JWT at the public edge, and the admin service verifies the signature, issuer, audience, subject, and required expiry again. For quick stats, the gateway looks up the organization through the user service using the bearer token, strips caller-supplied tenant context, and signs the resolved organization/user/timestamp for this exact route with `ADMIN_ORG_CONTEXT_SECRET`. The admin API rejects missing, altered, stale, or mismatched assertions. Owning user-service operations added for this API also verify the bearer token directly, so a forged `X-USER-ID` cannot select an account when a service is reached internally. Direct gateway access to `/api/user/v1/webhooks/**` is blocked; use the admin API routes above.
- Organization membership remains authoritative in the user service. This repository currently models one organization administered by one user; no project role or multi-membership behavior is inferred. Gateway resolution centralizes tenant context but still performs the user-service lookup on each quick-stats request; it is not a latency optimization by itself.
- Resource IDs select records but do not grant access. API-key revocation and webhook get/delete resolve the caller's organization first and scope the record operation to it.
- Credential creation is not retried automatically because an interrupted response could otherwise create an unobserved second key. A lost response may still require the customer to find and revoke the credential; durable idempotency support remains a release improvement.
- Tokens issued before the access/refresh `token_use` distinction are not accepted by the admin API. Coordinate token re-authentication on rollout; the current issuer/audience validation already invalidates prior-format session tokens.
- Secrets and signed identity are not written by this service to logs. Creation responses and tenant-specific API responses are `no-store`; downstream bodies and internal service addresses are not copied into public errors.
- The gateway remains responsible for TLS at the public boundary. The Compose network is internal-only for this service, but production network policy, TLS termination, secret provisioning, and release monitoring must be verified by deployment owners.
- `JWT_DELIVERY_SECRET` is shared with asset-onboarding and is used only to verify playback telemetry credentials. `ADMIN_ORG_CONTEXT_SECRET` must be a separate random secret of at least 32 bytes shared only by the gateway and admin API. Flyway migration `V1__playback_analytics.sql` creates the durable playback tables in the asset database; production DB permissions must allow these tables/indexes to be created.
- Callback URLs must use HTTPS on port 443 and resolve only to globally routable IPv4/IPv6 addresses. The delivery worker repeats the checks for every attempt, pins the request to the validated DNS answers, rejects redirects, bounds response handling, and enforces timeouts. Network-level egress restrictions remain a deployment defense-in-depth item.
- The first user-service Flyway migration deletes existing rows from `subscriptions` once. Customers will need to register those subscriptions again after deployment; the migration does not run as a recurring startup cleanup.

The current media owner still needs organization-filtered repository operations, an upload state contract, and cross-tenant tests. Those are concrete blockers for the omitted dashboard workflows, not simulated capabilities.

## Deliberately omitted capabilities

- The legacy user-service webhook routes are not reachable through the gateway; the user service retains private persistence and event-delivery lookup operations.
- Media, upload, processing status, and deletion are not exposed. Existing asset reads/deletes are not tenant-scoped, and media DTOs include fields such as push credentials. Add owner-service tenant-scoped operations and cross-organization tests before exposing these.
- API-key rotation is not atomic and is omitted. Create a new key and revoke the old one as separate explicit operations.
- Billing, usage analytics, team roles, project/environment management, event replay, and live-stream controls are not implemented.

## Local development and deployment

The module can be tested by installing its shared dependency first (`mvn -f common-lib/pom.xml install -DskipTests`), then running `mvn -f admin-api/pom.xml test`. For local execution, configure `JWT_USER_SECRET`, `JWT_DELIVERY_SECRET`, and `ADMIN_ORG_CONTEXT_SECRET` (at least 32 random bytes), run Eureka and the API gateway, and set `USER_API_BASE_URL` (default `http://localhost:8001/api/user`) and `USER_MANAGEMENT_API_BASE_URL` (default `http://localhost:8080`). Organization operations use the gateway; API credential and webhook management use the user service's private management backend. Docker Compose keeps the admin and user services on the internal `app-net` without publishing their ports; public access is through the gateway.

The OpenAPI document is available from the gateway at `/api/admin/v3/api-docs`. `/actuator/health` is intended for internal health checks and exposes no details.
