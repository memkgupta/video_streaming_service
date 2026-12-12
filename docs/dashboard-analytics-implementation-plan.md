# Dashboard playback, delivery, and AI-usage analytics plan

## Goal and scope

Extend `GET /api/admin/v1/dashboard/quick-stats` with trustworthy, organization-scoped metrics for:

- Playback volume
- Delivered traffic
- Total watch time
- Traffic by region, device, bandwidth, and playback quality
- AI credits used today and over the account lifetime

PostgreSQL rollups/ledgers are the source of truth. Kafka carries events; Redis remains a rebuildable cache, never the only record of usage. The browser/client must not be able to choose the organization used for aggregation.

## Metric definitions

Agree on these definitions before implementation and expose units in the API:

| Metric | Definition |
| --- | --- |
| Playback volume | Distinct qualifying playback sessions started. Deduplicate by `sessionId`; do not count playlist/segment prefetch as a play. |
| Total watch time | Sum of validated intervals during which media is actively playing. Exclude paused time and seek jumps; cap each heartbeat interval and deduplicate by session sequence. |
| Delivery traffic | Actual response bytes served by the CDN for media objects, not encoded bitrate multiplied by duration. Exclude manifests, keys, errors, and unrelated site assets unless a separate metric is requested. |
| Region | Country/region attributed by the CDN edge log. Do not retain raw viewer IP in analytics tables. |
| Device | Normalized class reported by the player (`mobile`, `desktop`, `tv`, `tablet`, `other`); avoid storing raw user-agent strings. |
| Bandwidth | Player-measured throughput bucket, with the sampling method and bucket boundaries versioned. This is client-observed, not CDN egress. |
| Quality | Rendition/resolution actually selected by the player for the playback interval. Do not infer it from the source asset's maximum quality. |
| AI credits | Successful billable AI usage converted using a versioned credit-rate table. Retries must not double charge; failed calls are zero-credit unless partial usage is explicitly billable. |

Return the reporting period and timezone with time-windowed metrics. Keep `today` in the configured dashboard timezone and define `total` as lifetime for that organization.

## Event and data flows

### 1. Playback telemetry

1. Add a playback event endpoint through the gateway, authenticated with the existing playback/delivery session credentials. The server resolves `mediaId -> orgId` from trusted media state; it ignores client-supplied tenant IDs.
2. Update the playback SDK to batch `PlaybackProgress` events (for example every 15–30 seconds and on pause/end). Include `eventId`, `sessionId`, monotonically increasing `sequence`, `mediaId`, event time, current position, playing/paused state, normalized device class, selected rendition, and sampled throughput.
3. Derive watch-time deltas server-side from consecutive valid playing observations. Reject impossible jumps, negative durations, stale sequence numbers, and intervals longer than the heartbeat cap. Keep a session-start event separate so volume does not depend on heartbeat arrival.
4. Publish accepted events to a tenant-keyed `playback-events` topic. Partition by `orgId` plus a stable session key, while ensuring events for one session retain order.

### 2. CDN delivery traffic

1. Enable CloudFront standard or real-time access logs for the media distribution and build an ingestion job/worker to parse them into a `delivery-usage` topic or directly into a durable staging table.
2. Map logged object paths to media, rendition, and organization using trusted asset metadata in `vsnt_assets`. Treat unmapped paths as unclassified and alert rather than guessing the tenant.
3. Use CDN-reported response bytes and status. Filter errors, keys, manifests, and non-media paths according to the agreed definition.
4. Use CDN-provided country/region fields for geography. For device/quality attribution, first verify that logs can safely correlate to a playback session and rendition. If correlation is unavailable, use player-reported bytes as a clearly labeled estimate; do not present it as exact CDN egress.
5. Never put bearer tokens, signed cookies, or other credentials into a URL/query parameter to make log correlation easier. If a correlation token is required, make it short-lived, opaque, non-authorizing, and ensure logs do not capture secrets.

### 3. AI credit ledger

1. Identify all billable AI operations in `ai_service` (generation, embedding, transcription/other supported features) and define the credit conversion policy with a versioned rate table.
2. After the provider result and actual usage are known, write one immutable usage-ledger row and publish an `ai-usage` event with `eventId`, `orgId` resolved from the authenticated request/resource, feature, model/provider, input/output units, credits, rate version, outcome, and occurrence time.
3. Use an idempotency key based on the logical request, not the transport retry. Persist a unique constraint so retries/replays cannot create duplicate charges. Store failed/partial outcomes for audit but apply the agreed billing rule.
4. Keep raw prompts, generated content, API keys, and personal data out of the usage event and ledger.

## Durable storage and aggregation

- Add append-only PostgreSQL tables for playback events, CDN delivery records (or deduplicated log references), and AI usage ledger entries. Add indexes on `(org_id, occurred_at)`, session/event IDs, and asset/path mapping keys; apply retention and privacy policy before storing raw events long term.
- Add hourly and daily rollup tables keyed by organization, period, and required dimension. Store sums/counts sufficient to recompute averages; do not average averages. Use additive upserts with unique event IDs or deduplication tables so Kafka replay is safe.
- Use Kafka Streams for filtering/normalization and near-real-time cache invalidation/rollup updates, but commit source offsets only after durable/idempotent processing. Add retry/DLQ handling and replay procedures.
- Keep Redis dashboard keys tenant-scoped and rebuildable from the rollups. Cache misses query rollups/ledger, not raw CDN logs. Events update or invalidate affected keys; TTL is bounded by the reporting-day boundary.

Suggested topic names: `playback-events`, `delivery-usage`, and `ai-usage`. Set retention, partitions, schemas, compatibility policy, consumer group IDs, and dead-letter topics explicitly before production use.

## API changes

Extend the quick-stats response with explicitly unit-labeled values, for example:

```json
{
  "playbackVolumeToday": 0,
  "playbackVolumeTotal": 0,
  "deliveryBytesToday": 0,
  "deliveryBytesTotal": 0,
  "watchSecondsToday": 0,
  "watchSecondsTotal": 0,
  "trafficBreakdownToday": {
    "regions": [],
    "devices": [],
    "bandwidthBuckets": [],
    "qualities": []
  },
  "aiCreditsToday": 0,
  "aiCreditsTotal": 0
}
```

The concrete DTO should include units, period boundaries, and a data-quality/source indicator where a dimension is estimated or unavailable. Keep grouping dimensions allow-listed; do not accept arbitrary SQL/group-by fields. Enforce the current no-store HTTP policy and derive `orgId` from the verified session exactly as the existing quick-stats route does.

## Delivery milestones

1. **Contract and definitions:** document units, qualification rules, timezone, retention, privacy, attribution, AI rates, and dimensions; publish versioned event schemas.
2. **Playback volume/watch time:** implement trusted event ingestion, SDK batching, idempotency, PostgreSQL rollups, then expose these fields behind a feature flag.
3. **AI credits:** add ledger and idempotent provider instrumentation, validate totals against provider usage, then expose today/lifetime totals.
4. **CDN delivery:** enable and ingest CDN logs, reconcile bytes with CDN reports/invoices, then expose delivery bytes and region.
5. **Breakdowns:** add device/quality/bandwidth attribution after correlation quality is verified. Label player-observed/estimated values distinctly from CDN-measured bytes.
6. **Cache and operations:** add Redis invalidation/rebuild, dashboards/alerts for lag, duplicate drops, DLQ volume, unmapped CDN paths, and rollup reconciliation; document replay and retention procedures.

Do not launch all dimensions at once: playback/watch and AI usage can ship independently of CDN-log integration.

## Validation and acceptance criteria

- Cross-organization tests prove one tenant cannot write events or read another tenant's rollups, even with forged `orgId` fields.
- Duplicate, delayed, out-of-order, and replayed Kafka messages do not inflate plays, watch time, bytes, or AI credits.
- Playback tests cover pause/resume, seek, backgrounding, dropped final events, long heartbeat gaps, and session restart.
- CDN ingestion tests cover cache hits/misses, range responses, retries, 4xx/5xx, manifests, keys, rendition mapping, and unknown paths; daily byte totals reconcile within an agreed tolerance to CDN reports.
- AI tests cover retries, timeout-after-provider-success, partial usage, provider usage fields, rate-version changes, and idempotent ledger insertion.
- Rollup totals equal source-ledger totals for sampled organizations and time windows. Redis deletion/rebuild returns equivalent dashboard values.
- Privacy tests ensure raw IP, authorization material, signed URLs/cookies, and prompts do not enter analytics events, logs, or public responses.
- Load tests verify the player event rate, Kafka lag, rollup write rate, and dashboard p95 latency at expected peak traffic.
