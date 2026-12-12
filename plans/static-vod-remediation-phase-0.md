# Static VOD remediation — Phase 0: state and event contracts

**Status:** planned  
**Scope:** static VOD only; establish the contracts required by phases 1–5 before changing
multipart-finalization, moderation, worker retry, or playlist publication behavior.

## Objective

Make `(mediaId, assetId)` the immutable identity of one static-VOD pipeline run. A worker result
must apply only when both IDs identify the current source asset for that media. No event is allowed
to infer its asset from mutable `Media.videoAsset`.

Phase 0 is complete when:

- static upload and media states have one documented, enforced transition table;
- every VOD job/result contract includes `mediaId`, `assetId`, `eventId`, and
  `schemaVersion`;
- a completion event carries a durable output manifest;
- duplicate events are harmless and stale-asset events are deliberately ignored;
- creating a replacement upload cannot silently repoint a media while its previous asset is active;
- producer-confirmation and consumer-ack rules are documented and testable.

## Current baseline

| Area | Current behavior | Risk |
| --- | --- | --- |
| Upload state | `UploadStatus` has no `FINALIZING`; `UploadService.finishUpload` writes `COMPLETED` before S3 multipart completion. | A failed complete call leaves a false terminal state. |
| Media state | `MediaStatus` has `CREATED`, `PROCESSING`, `READY`, `FAILED`, and `BLOCKED`, but no transition guard. | Any caller can overwrite a terminal state. |
| Upload finish | `VideoUploadHandler` changes media to `PROCESSING` and publishes work in-process. | State and dispatch are not recoverably coupled. |
| Moderation | `ModerationUpdateDTO` has `jobId` (media ID) and `assetId`, but `StaticModerationUpdateHandler` builds the job from `media.getVideoAsset()`. | A replacement upload can cause a verdict for asset A to transcode asset B. |
| Completion | Both worker and onboarding define duplicate `TranscodingFinishEventDTO` classes containing only `mediaId` and `mediaType`. | A stale finish can publish the current replacement asset. |
| Events | RabbitMQ jobs and Kafka payloads have no schema version, event ID, idempotency key, or manifest. | Consumers cannot safely deduplicate or prove all outputs exist. |
| Delivery guarantees | RabbitMQ producers do not wait for publisher confirms; the VOD worker ACKs inside an unobserved `thenAccept`; Kafka sends are callback-only. | Acknowledgement can occur before durable downstream publication. |

Relevant current files:

- `asset_onboarding/.../entities/enums/UploadStatus.java`
- `asset_onboarding/.../entities/enums/MediaStatus.java`
- `asset_onboarding/.../services/UploadService.java`
- `asset_onboarding/.../strategies/asset/StaticVideoAssetCreation.java`
- `asset_onboarding/.../listeners/VideoUploadHandler.java`
- `asset_onboarding/.../listeners/moderation/StaticModerationUpdateHandler.java`
- `asset_onboarding/.../dtos/media/events/TranscodingFinishEventDTO.java`
- `vod_transcoding_worker/.../dtos/TranscodingFinishEventDTO.java`
- `vod_transcoding_worker/.../App.java`
- `vod_transcoding_worker/.../SegmentEventProducer.java`

## Decisions

1. **Pipeline identity:** `mediaId` is a UUID string and `assetId` is the source `Asset.id` as a
   decimal string. Their ordered pair is immutable for a run. `assetId` is never derived from a
   current media relationship when consuming a message.
2. **Contract ownership:** versioned VOD command/result DTOs move to `common-lib`. Producers and
   consumers must use those classes rather than their local duplicate DTOs.
3. **Compatibility:** introduce V2 payloads additively. Consumers accept V1 only during a
   short, explicitly configured migration window; V1 completion events must not be allowed to
   mark media `READY`, because they cannot prove the asset identity or manifest.
4. **Replacement policy:** reject a new static video upload if the current video asset is in a
   non-terminal state. A future replacement API must explicitly supersede the former asset,
   record why and when, and invalidate its pending jobs before changing `Media.videoAsset`.
5. **Terminal ownership:** `READY`, `FAILED`, and `BLOCKED` are terminal for a pipeline identity.
   A terminal event for an old asset is recorded/observable but must not alter the current media.
6. **No implied exactly-once delivery:** brokers remain at-least-once. Database uniqueness,
   deterministic idempotency keys, and transactional outbox records provide effectively-once
   business effects.

## 1. State machine

### 1.1 Asset upload/pipeline states

Add `FINALIZING`, `READY`, and `BLOCKED` to `UploadStatus`. Retain `COMPLETED` to mean only
"the source multipart object is durable"; it is not publishable.

| From | Permitted transition | Owner / trigger |
| --- | --- | --- |
| `INITIATED` | `UPLOADING`, `FINALIZING`, `CANCELLED` | first part, valid zero-part finalize if supported, cancellation |
| `UPLOADING` | `PAUSED`, `FINALIZING`, `CANCELLED` | pause, finalize, cancellation |
| `PAUSED` | `UPLOADING`, `FINALIZING`, `CANCELLED` | resume, finalize with already-uploaded parts, cancellation |
| `FINALIZING` | `COMPLETED`, `UPLOADING`, `PAUSED`, `FAILED` | S3 success; retryable S3 failure returns to the prior resumable state; unrecoverable finalization failure |
| `COMPLETED` | `PROCESSING`, `FAILED`, `CANCELLED` | recoverable dispatch/outbox pickup; validation failure; explicit supersession |
| `PROCESSING` | `READY`, `FAILED`, `BLOCKED`, `CANCELLED` | manifest-validated publication, terminal worker failure, moderation rejection, explicit supersession |
| `READY`, `FAILED`, `BLOCKED`, `CANCELLED` | none | terminal |

Rules:

- Repeating a transition that has already achieved the requested state is a successful no-op.
- `FINALIZING` must persist the multipart `uploadId`, S3 key, supplied ETags, and the prior
  resumable state so retries do not need client reconstruction.
- Only the matching current asset may move a media pipeline forward. A stale asset may be moved to
  `CANCELLED` by an explicit supersession operation, never to `READY`.

### 1.2 Static-media states

Keep the existing enum for this phase; add a central transition service that governs writes.

| From | Permitted transition | Notes |
| --- | --- | --- |
| `CREATED` | `PROCESSING`, `FAILED`, `BLOCKED` | `PROCESSING` begins only after a source asset has completed finalization and dispatch is durable. |
| `PROCESSING` | `READY`, `FAILED`, `BLOCKED` | `READY` requires the completion manifest and playlist publication checks from later phases. |
| `READY`, `FAILED`, `BLOCKED` | none | terminal for the selected asset. A replacement is a separate explicit workflow, not a transition back to `PROCESSING`. |

`Media.active=false` remains a deletion/access-control concern, not a substitute for a pipeline
terminal status. Moderation rejection sets both `media.status=BLOCKED` and
`asset.uploadStatus=BLOCKED`.

### 1.3 Enforcement implementation

1. Add `StaticVodStateMachine` (or equivalent service) in `asset_onboarding` with
   `transitionAsset(asset, target, reason)` and `transitionMedia(media, target, reason)`.
2. Route every direct `setUploadStatus`/`setStatus` in static VOD paths through that service:
   `StaticVideoAssetCreation`, `UploadService`, `VideoUploadHandler`,
   `StaticModerationUpdateHandler`, transcoding completion/failure listeners, and playlist
   publication.
3. Add `pipelineReason`, `pipelineUpdatedAt`, and `pipelineFailureStep` to `Asset`; store a
   concise non-secret reason suitable for the API and logs. Hibernate currently uses
   `ddl-auto=update`; add an explicit production migration before production rollout rather than
   relying on that setting.
4. Add optimistic locking (`@Version`) to `Media` and `Asset`, then retry the small number of
   expected contention cases by re-reading and re-evaluating the transition.

## 2. Versioned VOD contracts

Create `common-lib/.../dtos/vod/` and migrate static VOD producers/consumers to the following
wire model. Use explicit `@JsonProperty` snake_case names; do not rely on Java field naming.

```text
PipelineIdentity
  schema_version: integer (initially 2)
  event_id: UUID
  occurred_at: RFC-3339 instant
  media_id: UUID
  asset_id: decimal string
  pipeline_key: "vod:{media_id}:{asset_id}"

VodTranscodeJob extends PipelineIdentity
  source_key: string
  source_bucket: string
  encryption_key_ref: string       # reference, never raw AES material in logs or events
  attempt: integer
  idempotency_key: "vod:{media_id}:{asset_id}:transcode"

VodModerationJob extends PipelineIdentity
  content_url: string
  content_type: "static_video"
  idempotency_key: "vod:{media_id}:{asset_id}:moderation"

VodModerationResult extends PipelineIdentity
  moderation_status: APPROVED | FLAGGED | REJECTED | ERROR
  result: moderation report
  idempotency_key: "vod:{media_id}:{asset_id}:moderation-result:{result_revision}"

VodTranscodingCompleted extends PipelineIdentity
  manifest: CompletionManifest
  idempotency_key: "vod:{media_id}:{asset_id}:transcode-completed:{manifest.digest}"

VodTranscodingFailed extends PipelineIdentity
  failed_step: enum
  failure_code: stable machine-readable code
  failure_reason: safe human-readable summary
  attempt: integer
  retryable: boolean
  idempotency_key: "vod:{media_id}:{asset_id}:failed:{failed_step}:{attempt}"
```

`event_id` identifies one emitted message. `idempotency_key` identifies one business effect and is
stable across redelivery. Kafka record keys and RabbitMQ message headers must use `pipeline_key`;
this keeps records for a pipeline identity ordered within a Kafka partition and traceable in
RabbitMQ.

### 2.1 Completion manifest

Define an immutable `CompletionManifest` carried by `VodTranscodingCompleted` and persisted with
the asset before publication:

```text
manifest_version: 1
source_key: string
output_prefix: "transcoded/{assetId}/"
renditions: [
  {
    resolution: 360p | 480p | 720p | 1080p,
    playlist_key: string,
    segment_count: integer > 0,
    first_sequence: integer >= 0,
    last_sequence: integer >= first_sequence,
    duration_ms: integer > 0,
    segments_digest: SHA-256
  }
]
master_playlist_key: string
completed_at: RFC-3339 instant
digest: SHA-256 of canonical manifest JSON
```

Validation rules:

- the configured rendition set is exact; missing, duplicate, empty, or unexpected renditions
  fail the pipeline;
- `last_sequence - first_sequence + 1 == segment_count`;
- each persisted segment must match `(assetId, rendition, sequence)` in the declared range;
- manifest `assetId` and `mediaId` must match the enclosing event;
- a later phase may add captions to the manifest, but caption success does not block VOD
  readiness under the current product rule.

Persist the canonical JSON, digest, event ID, and processed timestamp in a new
`AssetCompletionManifest` table with a unique `asset_id`. Persist received-event keys in
`ProcessedPipelineEvent(consumer_name, idempotency_key)` with a composite unique constraint.
These tables are the deduplication audit trail; do not use an in-memory set.

## 3. Current-asset and replacement protection

1. Add `AssetRepository.findByIdAndMediaId(assetId, mediaId)` and a `MediaService` helper that
   checks all of the following in one transaction:
   - media exists and is active;
   - asset exists and belongs to that media;
   - asset is the current `media.videoAsset`;
   - its state permits the requested event.
2. Every moderation update, transcode job/result, segment update, finish event, failure event,
   and playlist request must call that helper before causing a state transition or publication.
3. Change `StaticModerationUpdateHandler` to load `update.assetId` directly. It must use that
   asset's key and ID to create the transcode job, after verifying it is current; it must never use
   `media.getVideoAsset()` as a substitute.
4. In `MediaController.startUploadVideo`, lock the media row and reject a second upload while its
   current video asset is `INITIATED`, `UPLOADING`, `PAUSED`, `FINALIZING`, `COMPLETED`, or
   `PROCESSING`. Return `409` with the existing asset ID and state.
5. Do not build implicit "replace" behavior into the existing start-upload endpoint. Add a later,
   separate `supersede` command requiring an explicit idempotency key. It must cancel the old
   asset, record `superseded_by`, and only then attach the new asset.

## 4. Dispatch, idempotency, and acknowledgement rules

### 4.1 Transactional outbox

Add `PipelineOutbox` in `asset_onboarding` with `id`, `pipeline_key`, `event_type`,
`schema_version`, `idempotency_key`, JSON payload, destination, attempts, and publication time.
In the same database transaction that changes durable pipeline state, write the outbox row:

- source upload finalized → moderation or transcode command;
- moderation approved → transcode command;
- terminal result recorded → media update/notification event.

An outbox publisher is responsible for broker publication with confirms and only marks the row
published after confirmation. This closes the database-commit / broker-publish gap; it is required
before Phase 1 changes the finalize order.

### 4.2 RabbitMQ rules

- Configure durable queues/exchanges and publisher confirms.
- A producer records an outbox row before sending; it treats a negative confirm, timeout, or
  returned unroutable message as unpublished and retries the outbox record.
- A worker ACKs the original delivery **only after** either:
  1. its successor command/result has received a positive broker confirm, or
  2. it has durably recorded a terminal failure through its outbox.
- Transient failures republish with the same `pipeline_key`, the next attempt number, and a
  confirmed publish before ACKing the original delivery.
- Malformed or unsupported messages are sent to a DLQ with the event ID and a failure reason;
  they are not silently ACKed.

### 4.3 Kafka rules

- Kafka producers enable idempotence and return `Future<RecordMetadata>`; callers wait for
  successful send before publishing a dependent completion event.
- Use `pipeline_key` as the record key for commands, segment updates, completion, and failure.
- Each consumer inserts `ProcessedPipelineEvent` and applies its state change in the same database
  transaction. On duplicate-key conflict, it returns success without repeating side effects.
- Consumers throw retryable failures so the configured bounded retry/DLT policy can act. Stale
  events are non-retryable successful no-ops, but increment a `stale_pipeline_event_total` metric.

## 5. Implementation sequence

1. **Contract tests first**
   - Add JSON fixture tests in `common-lib` for each V2 contract, required fields, snake_case
     names, schema version, and round-trip compatibility.
   - Add a contract matrix documenting RabbitMQ queues, Kafka topics, producer, consumer, key,
     and V1/V2 acceptance period.
2. **State model and persistence**
   - Extend `UploadStatus`, create `StaticVodStateMachine`, add version/reason/failure fields,
     completion-manifest, processed-event, and outbox persistence.
   - Add migration scripts for deployed PostgreSQL environments; retain `ddl-auto=update` only
     for local development.
3. **Asset-current guard and replacement rejection**
   - Add repository/service lookups, locking, 409 API behavior, and stale-event no-op outcome.
4. **Common-contract migration**
   - Replace duplicated VOD job, finish, and failure DTOs in `asset_onboarding` and
     `vod_transcoding_worker`.
   - Update `moderation_worker/app/dtos/dtos.py` and worker serialization to the same snake_case
     V2 fields. Do not use the obsolete `moderation_worker/app/main.py` message shape as a second
     protocol.
5. **Outbox and acknowledgement primitives**
   - Add publisher-confirm configuration, outbox publisher, processed-event transaction helper,
     and common structured logging fields (`mediaId`, `assetId`, `eventId`,
     `idempotencyKey`, `attempt`).
6. **Wire only the identity checks**
   - Update existing upload, moderation, worker finish/failure, and Kafka listener paths to
     require the new identity. Defer the behavioral work promised by phases 1–4 (multipart
     sequencing, retry implementation, manifest-gated playlist generation) to those phases.
7. **Remove legacy paths**
   - After all deployed producers emit V2 and consumer lag is clear, reject V1 commands/results,
     remove local duplicate DTOs, and delete dual-read code.

## 6. Tests and acceptance checklist

### Unit and persistence tests

- [ ] Every valid and invalid asset/media transition is covered, including idempotent repeats.
- [ ] `READY`, `FAILED`, and `BLOCKED` cannot transition back to processing.
- [ ] A completion/failure/moderation result for `(media, oldAsset)` does not mutate
      `media.videoAsset`, media status, or the current asset.
- [ ] A duplicate `event_id`/`idempotency_key` produces one state change and one notification.
- [ ] A new upload request while a prior asset is active returns `409` and creates no S3 multipart
      upload or asset row.
- [ ] Completion-manifest validation rejects missing variants, invalid ranges, zero segment counts,
      wrong identity, and altered digest.
- [ ] Optimistic-lock contention re-evaluates the state and never overwrites a terminal outcome.

### Messaging tests

- [ ] Each V2 fixture is consumable by onboarding, VOD worker, and moderation worker.
- [ ] RabbitMQ original delivery is not ACKed until a successor publish is positively confirmed.
- [ ] Negative confirm/timeout leaves the outbox unpublished and the delivery retryable.
- [ ] Kafka duplicate delivery is a successful no-op; transient persistence failure reaches retry
      then DLT; stale identity is observable and committed.
- [ ] A V1 finish payload cannot set a media `READY`.

### Operational checks

- [ ] Dashboard/log correlation exposes `(mediaId, assetId)`, event ID, attempt, transition, and
      terminal reason without source URLs, tokens, or encryption keys.
- [ ] Alert on long-lived `FINALIZING`/`PROCESSING`, unpublished outbox backlog, stale-event rate,
      duplicate-event rate, and DLQ depth.
- [ ] The V1 acceptance deadline, rollback behavior, and replay procedure are documented before
      deployment.

## Out of scope for Phase 0

- Correcting multipart finalization order and pause/resume implementation (Phase 1).
- Enabling/health-checking moderation and its full dispatch behavior (Phase 2).
- Worker future composition, watcher failures, Kafka send waiting, and retry mechanics (Phase 3).
- Playlist persistence/publication validation and terminal-failure handling (Phase 4).
- HLS key authorization and public delivery URLs (Phase 5).

Phase 0 deliberately supplies the invariants those changes depend on; it does not claim the
pipeline is reliable until the dependent phases land.
