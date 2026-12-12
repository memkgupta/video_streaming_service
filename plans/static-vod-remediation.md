# Static VOD pipeline remediation plan

## Scope
Fix static VOD from multipart upload through moderation, transcoding, HLS playlist publication, encrypted delivery, and terminal failure handling.

## Success criteria
- Each upload reaches exactly one terminal state: `READY`, `FAILED`, or `BLOCKED`.
- `READY` is set only after all renditions and segments are durable and playlists are uploaded.
- Retries, duplicate events, stale worker messages, and replacement uploads cannot publish the wrong asset.
- A remote standard HLS player can retrieve the encryption key without custom headers.
- Pause/resume and multipart finalization are valid, retryable state transitions.

## Phase 0 — state and event contracts
1. Define permitted `Asset.uploadStatus` and `Media.status` transitions, including `FINALIZING`, `PROCESSING`, `READY`, `FAILED`, and `BLOCKED`.
2. Add `assetId` to the VOD finish event; use `(mediaId, assetId)` as immutable pipeline identity.
3. Define event idempotency keys and a completion manifest: rendition set, sequence/count ranges, and failure reason/step.
4. Prevent concurrent replacement uploads, or explicitly supersede/cancel the prior asset before changing `media.videoAsset`.
5. Document RabbitMQ/Kafka acknowledgement rules: ACK only after durable downstream publication or durable failure recording.

## Phase 1 — upload correctness
1. Validate that finalize-request `uploadId` and `key` belong to the selected asset.
2. Change finalization order: validate → mark `FINALIZING` → complete S3 multipart upload → mark `COMPLETED` → enqueue processing through an outbox/recoverable pending-job record.
3. On S3 failure, retain a retryable non-terminal state and do not invoke the upload-finish listener.
4. On first chunk transition `INITIATED → UPLOADING`; support pause/resume idempotently and permit chunks after resume.
5. Reject finalization of completed assets idempotently, returning the prior result instead of dispatching duplicate work.

## Phase 2 — moderation and dispatch safety
1. Carry and validate `mediaId` and `assetId` in moderation jobs/results.
2. Build the transcode job from `update.assetId`, not `media.videoAsset`; verify the asset belongs to the media and is still current.
3. Ignore stale moderation results without changing media state.
4. Enable and health-check the moderation worker, or reject moderation-enabled uploads when unavailable.
5. Publish jobs with confirms/outbox support and deterministic idempotency keys.

## Phase 3 — transcoder terminal semantics
1. Replace `thenAccept` in `vod_transcoding_worker/App.java` with an observed composed future (`whenComplete`/`handle`).
2. Route all synchronous and asynchronous failures through one bounded retry handler.
3. Republish with publisher confirms before ACKing the original RabbitMQ delivery.
4. Emit a typed terminal failure event after exhausted retries; ACK only after it is durable.
5. Make `HlsDirectoryWatcher` collect permanent segment failures and complete exceptionally; never finish a job with missing segments.
6. Make Kafka send methods return futures; await segment send acknowledgements before emitting finish.
7. Include and validate a rendition/segment output manifest before completion.

## Phase 4 — consume, persist, and publish correctly
1. Add a dedicated `transcodingFailedFactory` for `TranscodingFailedDTO`; wire `asset-transcoding-fail` to it.
2. Implement `TranscodingFailedListener` to mark the matching media/asset `FAILED`, persist a reason, and emit one failure notification.
3. Add bounded Kafka retries and dead-letter topics for all VOD consumers.
4. Before playlist generation, verify persisted rows match the finish manifest for every rendition; retry generation while consumer lag exists.
5. Treat missing or empty variants as an error; remove the 4-second fallback that permits empty VOD playlists.
6. Upload all variants, then master, then atomically persist CDN URL and `READY` and emit `MEDIA_PUBLISHED` via an outbox.
7. Make completion handling idempotent and ignore stale-asset finish events.

## Phase 5 — encrypted delivery
1. Replace the hardcoded localhost key URI with a configured public delivery base URL.
2. Use player-compatible authorization: recommended short-lived signed query token scoped to `(mediaId, assetId)`, or CloudFront signed cookies/key groups.
3. Update `KeyServer` to verify that delivery credential and asset/media relationship; remove `X-ASSET-ID` requirement for HLS key requests.
4. Configure no-store/cache behavior for key responses.
5. Test master → variant → key → encrypted segment from a non-localhost client with no custom headers.

## Test plan
### Unit
- Upload state transitions, invalid upload ID/key rejection, idempotent finalization, pause/resume.
- Replacement uploads and stale moderation/finish events.
- Async transcode failure, retry count, publish-confirm/ACK ordering, and watcher failure propagation.
- Failure-event deserialization and `FAILED` transition.
- Playlist manifest validation, duplicate completion, and key-token verification.

### Integration
- Happy path: multipart upload → four HLS variants → persisted segments → master playlist → `READY`.
- FFmpeg, S3 segment-upload, and Kafka failures always produce `FAILED`, never `READY`.
- Delayed segment consumer prevents premature playlist publication.
- A second upload is rejected or explicitly supersedes the first; stale events cannot alter current delivery.
- Approved, flagged, rejected, and unavailable moderation cases.
- Remote HLS player decrypts an encrypted segment.

## Rollout order
1. Add tests and observability; deploy failure-consumer/status fix first.
2. Deploy asset-aware event contracts with backward-compatible consumers.
3. Deploy upload state-machine and stale-asset protections.
4. Deploy worker retry, acknowledgement, watcher-failure, and manifest gating.
5. Deploy transactional playlist publication.
6. Deploy key-delivery migration, supporting both paths briefly if needed.
7. Remove legacy event/key paths after all producers and consumers migrate.

## Observability
- Metrics: state age, retry counts, failed segments, manifest retries, stale-event drops, DLT depth, and key authorization failures.
- Include `mediaId`, `assetId`, event ID, retry count, and terminal reason in structured logs.
- Alert on long-lived `PROCESSING`/`FINALIZING`, moderation queue backlog, DLT records, and manifest mismatch.
