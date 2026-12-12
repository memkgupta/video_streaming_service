# To Fix — Prioritized Issue Register

Audited against the working tree on **2026-10-21**. Every item below was verified in code; the
`Where` line contains the exact file and symbol. Examples are written so they can be reproduced
locally with the Compose stack unless the item says otherwise.

Severity:

- **P0** — security, cross-tenant access, data loss, or a core VOD/live flow that cannot complete.
- **P1** — major correctness, delivery, or recovery bug; the happy path may work, but a realistic
  failure or boundary case produces a wrong or stuck result.
- **P2** — hardening, developer experience, and incomplete non-blocking features.

Suggested order is at the bottom. Do not build AI features on top of the P0 tenancy issues below.

---

## P0 — fix before new features

### P0-1. JWT signing key is hardcoded in three services

- **Where:** `api_gateway/.../utils/JWTService.java:32`,
  `asset_onboarding/.../utils/JWTService.java:46`, `user/.../services/JWTService.java:46`
- **Problem:** all three services sign and verify JWTs with the same literal Base64 key. The key is
  in the repository, so anyone who can read the source can mint a gateway access token, an
  asset delivery token, or a user token. The `secretKey` field is also assigned but never loaded
  from configuration.
- **Example:** generate an access token with `sub=<any-user>` and `assetId=<target-asset>` using
  the repository key, send it as `X-ACCESS-TOKEN` to the gateway, and use the returned
  `X-ASSET-ID` to watch the target media. No login or tenant membership check is involved.
- **Fix:** load one or more secrets from environment/secret storage (different secrets for user
  sessions and delivery tokens), fail startup when absent, rotate the current key, and add a test
  that rejects a token signed with the old literal.

### P0-2. `/watch` trusts a client-supplied `X-ASSET-ID` when an API key is present

- **Where:** `api_gateway/.../security/AccessTokenFilter.java:51-57`,
  `api_gateway/.../security/ApiKeyAuthenticationFilter.java:142-154`,
  `asset_onboarding/.../contoller/WatchController.java:62-76`
- **Problem:** the access-token filter explicitly forwards requests with **no** token. If API-key
  authentication has already populated the security context, the filter skips token processing
  entirely. `WatchController` then accepts any `X-ASSET-ID` supplied by the caller and only checks
  that it equals the media's current asset ID. A platform API key is therefore enough to bypass
  per-user delivery tokens.
- **Example:** with any tenant's `X-ACCESS-KEY` and `X-ACCESS-SECRET`, call
  `GET /api/asset_onboarding/v1/watch/{otherTenantMediaId}` with
  `X-ASSET-ID: <assetId>`. The request is authenticated by the API key and the spoofed asset header
  is accepted. Asset IDs are monotonically generated, so they are practical to enumerate.
- **Fix:** make `/watch` require an access token, reject missing/invalid tokens, always overwrite
  (never trust) `X-ASSET-ID` from verified claims, and verify that the token's asset belongs to
  the requested media and the media's org.

### P0-3. Media and AI APIs have no tenant scoping

- **Where:** `asset_onboarding/.../contoller/MediaController.java:91-150` (delete/get/list),
  `MediaController.java:202-209` (token generation), `ai_service/.../controllers/QueryController.java:18-21`,
  `ai_service/.../services/QueryService.java:28-33`
- **Problem:** the gateway injects `X-Org-Id`, but asset-onboarding and ai-service never read it.
  `getAll` uses `Specification.allOf()` and returns every org's media. `getMedia`, `deleteMedia`,
  `updateThumbnail`, and `generateTokens` look up by media UUID only. `QueryController` accepts a
  `mediaId` from the body and returns transcript answers without checking ownership.
- **Example:** tenant B calls `GET /api/asset_onboarding/v1/media` and receives tenant A's media
  IDs. It then calls `GET /api/asset_onboarding/v1/media/{id}`, `DELETE /v1/media/{id}`, or
  `POST /api/ai/v1/query` with tenant A's media ID and succeeds.
- **Fix:** derive org from the gateway-injected header (and strip any client-supplied value at the
  gateway), add `orgId` predicates to every repository read/write, and reject AI queries whose
  media does not belong to the caller's org. Add a cross-org test for each endpoint.

### P0-4. Live streams never end because `donePublish` omits `X-PUSH-KEY`

- **Where:** `rtmp_server/src/index.js:279-296` (`donePublish`),
  `asset_onboarding/.../contoller/LiveController.java:124` (`endLive`)
- **Problem:** `endLive` requires the `X-PUSH-KEY` header, but `donePublish` sends
  `PUT /end/{mediaId}` with no headers. The call returns `400`, and `donePublish` deletes the
  session mapping before the failed call, so there is no retry context. The media remains `LIVE`;
  the final playlist and `ENDED`/VOD transition never happen.
- **Example:** publish an RTMP stream, stop the publisher, and inspect the media: `status=LIVE`
  and the end event is absent. The rtmp-server log shows the PUT to `end/{mediaId}` failing with
  a missing-header error.
- **Fix:** keep the authenticated push key (or an internal session token) with the active stream
  and send it on end, or expose a separate internal end endpoint authenticated by a service
  credential. Only clear the session after a successful end call; retry/queue on failure.

### P0-5. Live moderation is not wired from start to block

- **Where:** `asset_onboarding/.../contoller/LiveController.java:73-113` (start does not create a
  moderation job), `live_stream_worker/.../dtos/TranscodingJob.java:3-9` (no `moderation` field),
  `live_stream_worker/.../services/JobProcessor.java:39-89` (moderation flag never read),
  `asset_onboarding/.../producers/MediaBlockedProducer.java:7-10` (empty),
  `rtmp_server/src/kafkaClient.js:15` (subscribes to `block-media`)
- **Problem:** the live start response advertises moderation, but no moderation job is created and
  the worker ignores the flag. The only block producer is a no-op, and even if it produced, the
  rtmp server listens on `block-media` while no code publishes to that topic. Live NSFW content is
  never blocked.
- **Example:** start a live media with `moderation=true`, publish an explicit stream, and wait.
  No segment/image is checked, `MediaBlockedProducer.send` does nothing, and the RTMP session
  continues until the publisher stops.
- **Fix:** define one moderation path for live (per-segment or sampled frames), publish results to
  the topic the rtmp server consumes, implement `MediaBlockedProducer`, persist blocked media so a
  restart still rejects it, and terminate the active RTMP session when a block arrives.

### P0-6. VOD moderation can stall forever because the worker is disabled

- **Where:** `docker-compose.yml:295-320` (`moderation-worker` is commented out),
  `asset_onboarding/.../listeners/VideoUploadHandler.java` (sends the moderation job before
  transcoding)
- **Problem:** with moderation enabled, the upload is published to the moderation queue and
  transcoding is only started by the moderation result. The Compose worker is commented out, so
  there is no consumer; the media stays `PROCESSING` indefinitely and playback never becomes
  available.
- **Example:** `POST /v1/media` with `moderation=true`, complete the upload, then poll the media.
  It remains `PROCESSING` forever; the moderation queue has one unconsumed message.
- **Fix:** enable the worker with a healthcheck and restart policy, add a startup/queue-depth
  health check, and fail fast (or explicitly bypass with a logged dev flag) when moderation is
  requested but no worker is available.

### P0-7. Transcoding failures are silently dropped

- **Where:** `asset_onboarding/.../listeners/TranscodingFailedListener.java` (empty),
  `asset_onboarding/.../config/kafka/consumers/KafkaConsumer.java:32-38` (fail topic uses the
  finish-event deserializer), `vod_transcoding_worker/.../App.java:129-177` (failure thrown inside
  `thenAccept` is never observed), `live_stream_worker/.../services/JobProcessor.java:174-177`
  (max retries are ACKed with no failure event)
- **Problem:** the VOD worker catches only synchronous setup errors. An exception while consuming
  the async transcode future is stored in an ignored future, so no failed event is published and
  no ACK/NACK decision is made. Even if a failed event were published, the listener is empty and
  the fail topic is configured with the finish DTO deserializer. Live drops the job after the
  retry limit without notifying asset-onboarding. The result is a media stuck in `PROCESSING` or
  `LIVE` with no error visible to the platform.
- **Example:** kill `ffmpeg` during a VOD job, or corrupt the source object. The worker does not
  publish a failure, the asset remains `PROCESSING`, and no retry/dead-letter record exists.
- **Fix:** observe the whole future (`.whenComplete`/`.exceptionally`), publish one typed failure
  event for every terminal failure, add a dedicated `transcodingFailedFactory` and listener that
  sets `MediaStatus.FAILED`, NACK/requeue transient failures, and ACK only after the failure event
  is confirmed. Do the same for live and preserve the original routing key.

### P0-8. VOD partial success is treated as full success

- **Where:** `vod_transcoding_worker/.../VideoTranscoder.java:87-89` (`runAllAsync` uses
  `anyMatch`).
- **Problem:** if one rendition's FFmpeg command fails, any other successful rendition makes the
  job report success. The finish handler then marks the media `READY` and writes a master playlist
  that advertises a missing variant.
- **Example:** constrain memory so the 1080p command fails while 360p succeeds. The media becomes
  `READY`; the master references 1080p, and players receive 404s or stall when switching.
- **Fix:** use `allMatch`, capture per-variant success/failure, and only emit finish when all
  configured variants succeeded. Otherwise emit a partial-failure event with the missing
  resolutions and either retry or mark the media failed.

### P0-9. Finish can race segment persistence and produce empty playlists

- **Where:** `vod_transcoding_worker/.../App.java:157-164` sends the finish event after the watcher
  completes; `asset_onboarding/.../strategies/playlist/SinglePlaylistGenerationStrategy.java:35-39`
  falls back to `maxDuration=4000` when no rows exist.
- **Problem:** segment events and the finish event are published asynchronously to different Kafka
  topics (and different consumers). The watcher joining only means the producer calls were made,
  not that the broker/consumer persisted the rows. The finish listener can run first, query zero
  segments, and still generate a syntactically valid but empty variant playlist.
- **Example:** slow the `asset-transcoding-updates` consumer, upload a video, and observe a
  `READY` media whose variant `.m3u8` has only headers. The fallback silently hides the missing
  rows instead of failing.
- **Fix:** flush/await all segment producer futures before sending finish, include the expected
  segment count/first-last sequence in the finish event, verify the rows (or an idempotent
  completion marker) before generating playlists, and retry generation when counts do not match.

### P0-10. Encrypted playback points at localhost and an auth-only key endpoint

- **Where:** `asset_onboarding/.../strategies/playlist/SinglePlaylistGenerationStrategy.java:49`
  (hardcoded `http://localhost:8001/api/asset_onboarding/v1/key/...`),
  `asset_onboarding/.../contoller/KeyServer.java:51` (`X-ASSET-ID` header required),
  `api_gateway/.../config/RouteValidator.java:12-25` (`/key` is not open)
- **Problem:** the AES key URI is valid only when the player runs on the same machine as the
  gateway. Standard HLS players cannot attach the required `X-ASSET-ID`/API-key headers to the key
  request. In the default `app.delivery.security.enabled=false` mode the key endpoint is still
  behind gateway authentication, so remote playback of encrypted VOD fails.
- **Example:** upload encrypted VOD with `CDN_RESOURCE_URL` pointing at a public host, open the
  generated master on another machine: the segment URLs work, but the key request goes to
  `localhost:8001` and/or returns `401`.
- **Fix:** make the key base URL configurable/public, issue a short-lived key token embedded in the
  playlist query (or use signed cookies/CDN key groups), and authorize key delivery by that token
  rather than a player-supplied header. Add an integration test that fetches the key from a
  non-local host.

---

## P1 — playback and pipeline correctness

### P1-1. Live catch-up playlist query references a non-existent `media` relation

- **Where:** `asset_onboarding/.../services/SegmentService.java:71-111`,
  specifically line 76 `root.get("media").get("id")`, and line 101 `segments.get(0)`.
- **Problem:** `TranscodedSegment` has a string `mediaId`, not a `media` association. The JPA
  criteria throws `IllegalArgumentException: Unable to locate Attribute with the given name
  [media]`. The empty-list case also indexes `get(0)` without a guard, and every entry is emitted
  with a hardcoded `#EXTINF:4.0`. In addition, `save` never populates `start`/`end`
  (`SegmentService.java:32-38`), so even after the query is fixed the offset filter cannot work.
- **Example:** request a catch-up playlist with `start=60000`:
  `GET /api/asset_onboarding/v1/watch/live/{mediaId}/720p/playlist.m3u8?start=60000`.
  The request returns `500`; after correcting the field it returns every segment as if `start=-1`.
- **Fix:** filter on `root.get("mediaId")`, set `start`/`end` from the segment DTO (or compute them
  from sequence and duration), return an empty-but-valid playlist when no segments exist, and
  cover both the live and catch-up branches with tests.

### P1-2. Live master playlist hardcodes localhost and the wrong port/path

- **Where:** `asset_onboarding/.../services/SegmentService.java:140-151` and `178-189`
  (`http://localhost:8001/...`, `http://localhost:8081/...`).
- **Problem:** variant URLs in the live master are generated with localhost, and the catch-up
  branch uses a different port. Inside Docker or on any remote player, the URLs either point at
  the player's own machine or at a port that is not exposed.
- **Example:** start a live stream in Compose and fetch the master through the gateway. The body
  contains `http://localhost:8001/api/asset_onboarding/v1/watch/live/...`; a browser on another
  machine cannot fetch those variants.
- **Fix:** build URLs from a configured public gateway/CDN base URL, include the correct API path,
  and add a test that asserts the generated host is not `localhost` in non-dev profiles.

### P1-3. Live HLS segments are unencrypted despite fetching an AES key

- **Where:** `live_stream_worker/.../config/FFMPEGConfigLive.java:7-53`
- **Problem:** the constructor accepts `encryptionKey` and the worker writes `key_info.txt`, but
  the FFmpeg command never includes `-hls_key_info_file`. The live output has no `EXT-X-KEY`
  tag; the encryption key is generated and fetched for nothing.
- **Example:** inspect a live variant playlist while streaming. It contains `#EXTINF` and `.ts`
  URLs but no `#EXT-X-KEY`. Anyone who obtains the segment URL can download clear video.
- **Fix:** add `-hls_key_info_file <keyInfoPath>` to the adaptive HLS command and ensure the
  public key URL is playable by the client (see P0-10 for key delivery). Add a playlist assertion
  that an `EXT-X-KEY` line exists.

### P1-4. A finished live recording is not watchable

- **Where:** `asset_onboarding/.../listeners/media/LiveMediaFinishHandler.java:30-40`
  (sets `MediaStatus.ENDED`), `asset_onboarding/.../contoller/WatchController.java:115-119`
  (allows only `READY` and `LIVE`), and the same handler never changes `mediaType` from `LIVE`.
- **Problem:** end-of-stream generates a VOD playlist and switches the asset to `VIDEO`, but the
  media status becomes `ENDED`, which the watch gate rejects. The media type also remains `LIVE`,
  so delivery would still use the live response branch if the status were allowed. `endLive` also
  calls the finish handler immediately, while the live worker may still be draining its last
  segments, so even a playable playlist can be incomplete.
- **Example:** end a live stream successfully, then call `GET /v1/watch/{mediaId}`. It returns
  `404` even though the recording playlist exists in S3.
- **Fix:** introduce an explicit `RECORDED`/`READY` state for completed live recordings (or allow
  `ENDED` in the watch gate), set `mediaType=STATIC`, and return the VOD response shape. Wait for
  the worker's segment drain/expected segment count before generating the final playlist, and add
  a live-to-VOD playback test.

### P1-5. Live retries publish to the literal queue `your-queue`

- **Where:** `live_stream_worker/.../services/JobProcessor.java:167-192`
- **Problem:** on a transient failure the worker publishes to the default exchange with routing key
  `"your-queue"`, not the configured job queue. The message is silently dropped, then the original
  delivery is ACKed. At the retry limit the worker also ACKs without a failure event.
- **Example:** make S3 or FFmpeg fail once. The log says `Retrying job`, but the job never returns
  to the live queue and the media stays `LIVE`.
- **Fix:** republish to `Secrets.RABBITMQ_QUEUE` (or the original routing key), wait for publisher
  confirms, and emit a terminal failure event before ACKing the last attempt.

### P1-6. Live completion is published to the segment-update topic

- **Where:** `live_stream_worker/.../SegmentEventProducer.java:110-116`
- **Problem:** `sendFinishEvent(AssetTranscodingCompletedEvent)` publishes a completion payload to
  `updateTopic` (`asset-transcoding-updates`). The asset-onboarding consumer for that topic expects
  a `TranscodingSegmentUpdateDTO`; the payload has no segment fields and fails conversion/handling.
  The actual finish topic is never used for this event.
- **Example:** a live worker finishes and logs a successful send, but asset-onboarding logs a
  deserialization/listener error and never runs the live finish handler.
- **Fix:** publish `TranscodingFinishEventDTO` to `finishTopic` (or remove the duplicate completion
  event if `LiveController.endLive` is the single source of truth). Keep the update and finish
  event types separate and test the consumer contract.

### P1-7. `startLive` creates a new asset on every reconnect

- **Where:** `asset_onboarding/.../contoller/LiveController.java:73-98`
- **Problem:** there is no idempotency check, no `mediaType == LIVE` check, and no existing
  `LIVE_VIDEO` asset lookup. Every RTMP reconnect creates another asset, overwrites
  `media.videoAsset`, and leaves the previous asset's segments orphaned. A static media can also be
  switched to live because the media type is not validated.
- **Example:** publish, drop the connection, and publish again. The media points at asset B while
  the first part of the recording is under asset A; the generated playlist only includes B.
- **Fix:** reject `startLive` for non-live media or non-live statuses, reuse an existing open asset
  for the same media/session, and atomically transition `OFFLINE -> LIVE`. Make the start endpoint
  idempotent by push key/session ID.

### P1-8. RTMP authentication happens after publishing begins

- **Where:** `rtmp_server/src/index.js:217-230` (`prePublish`) and `232-249` (`postPublish`)
- **Problem:** `prePublish` only checks RabbitMQ and the in-memory blocked set. The push key is sent
  to asset-onboarding in `postPublish`, after the RTMP session has started. If the start call
  fails, the catch only logs; the stream continues even though no media asset exists.
- **Example:** publish with an invalid `pushKey`. The RTMP connection is accepted and FFmpeg data
  flows; `startLive` returns `403`, but the publisher is not disconnected.
- **Fix:** validate the push key before accepting the publish (authenticate in `prePublish`), reject
  the session immediately on failure, and terminate the session if the backend start call fails.

### P1-9. The rtmp block list is in-memory only and is lost on restart

- **Where:** `rtmp_server/src/index.js:23` (`blockedMediaIds` Set), `index.js:193-200`
  (Kafka callback adds to the set), `index.js:226-229` (prePublish check)
- **Problem:** even after the producer/topic path is fixed (P0-5), the rtmp server only knows about
  blocks received during its current process lifetime. It never loads blocked media from the
  database at startup. Restarting the rtmp container clears the set, so a publisher can reconnect
  to a media that is still blocked in asset-onboarding.
- **Example:** block a live media, restart `rtmp-server`, then publish to the same media ID. The
  RTMP session is accepted because the Set is empty.
- **Fix:** persist blocked media (already `active=false`/`BLOCKED` in asset-onboarding), load the
  blocked set during rtmp startup, and re-check the database on every publish. Also terminate any
  active session when a new block arrives.

### P1-10. Refresh tokens are not exposed and the default implementation is broken

- **Where:** `asset_onboarding/.../config/DefaultDeliverySecurityConfig.java:84-113`,
  `asset_onboarding/.../entities/MediaAccessToken.java:21`,
  `asset_onboarding/.../contoller/MediaController.java:202-209`
- **Problem:** `MediaController` exposes only `generate-tokens`; no controller calls
  `DeliverySecurityConfig.refreshToken`. Even if a route were added, `generateTokens` never sets
  `createdAt`, so `refreshToken` throws a `NullPointerException`. If `createdAt` were set, the
  condition `createdAt.compareTo(now) <= validity` is true for every past `createdAt`, so the
  method would still reject every token. Refresh is unreachable and broken at the same time.
- **Example:** generate an access/refresh pair, wait for the 10-minute access token to expire, and
  look for a refresh route: there is none. Invoking the implementation directly fails on the null
  `createdAt`.
- **Fix:** add `POST /v1/media/{id}/tokens/refresh`, set `createdAt` on generation, and compare
  `now - createdAt` against the intended validity/expiry, using the refresh JWT's `exp` as the
  primary check. Return a typed 401 for expired/unknown tokens instead of a generic runtime
  exception.

### P1-11. Upload pause/resume cannot work

- **Where:** `asset_onboarding/.../services/UploadService.java:66-84`,
  `asset_onboarding/.../contoller/FileUploadController.java` (pause/resume endpoints),
  `asset_onboarding/.../entities/enums/UploadStatus.java`
- **Problem:** no code ever assigns `UploadStatus.UPLOADING`. `uploadChunk` accepts only
  `INITIATED`, while pause sets `PAUSED` and resume is intended to set `UPLOADING`. The pause
  branch therefore always rejects, and a resumed upload would still be rejected by
  `uploadChunk`.
- **Example:** start an upload, call pause immediately: the asset is still `INITIATED`, so pause
  returns `400 InvalidStateException`. If a resume is forced, the next chunk upload also throws
  `Not started`.
- **Fix:** set `UPLOADING` on the first chunk (and on resume), accept both `INITIATED`/`UPLOADING`
  in `uploadChunk`, and make pause/resume idempotent. Add a state-machine test for every
  transition.

### P1-12. Upload is marked completed before S3 multipart finalization succeeds

- **Where:** `asset_onboarding/.../services/UploadService.java:86-100`
- **Problem:** `finishUpload` sets the asset to `COMPLETED` before calling
  `s3Service.completeMultipartUpload`. If S3 fails, the asset is already terminal; the client
  cannot safely retry the same asset, and the transcode event was never published.
- **Example:** revoke S3 permission after the last part is uploaded. The database says `COMPLETED`
  while the object does not exist; retrying `complete-upload` fails because the multipart upload
  was already consumed/expired.
- **Fix:** complete the S3 multipart upload first, then mark the asset complete and publish the
  processing event in one transaction/outbox. On failure, leave the asset in an explicit
  `FINALIZING`/`FAILED` state and allow an idempotent retry.

### P1-13. Kafka consumers have no error handler or dead-letter path

- **Where:** `asset_onboarding/.../config/kafka/KafkaConsumerConfig.java` (error-handler block is
  commented), `asset_onboarding/.../config/kafka/consumers/KafkaConsumer.java:20-61`
- **Problem:** deserialization errors, missing media, and malformed segment events have no
  configured error handler or dead-letter route. The default retry policy is short and then
  logs/commits the record, so the event is lost without a trace; repeated failures can also
  re-run side effects. The AI consumer has the opposite problem: it catches every exception and
  acknowledges the record (see P1-14).
- **Example:** publish a segment event with a null `mediaId`. The consumer retries, then skips the
  record; the segment is missing from the playlist and no dead-letter record exists for replay.
- **Fix:** configure `DefaultErrorHandler` with a bounded `FixedBackOff`, add a dead-letter topic
  and alerting, and make listeners idempotent. Do not swallow exceptions inside listeners unless
  the event is explicitly ignorable.

### P1-14. AI transcript ingestion drops failures and useful metadata

- **Where:** `ai_service/.../config/KafkaConsumer.java:23-40`
- **Problem:** the listener wraps the whole ingest in `try/catch` and only logs. A down embedding
  server or a malformed document results in a committed offset and a permanently missing
  transcript. It also stores only `mediaId` and `chunkNumber`; the available `assetId`,
  `startTime`, and `endTime` are discarded, so results cannot cite a timestamp or a recording.
- **Example:** stop Ollama, publish a transcript, then restart Ollama; the transcript is never
  indexed. A later query returns no matches for words that are clearly in the video.
- **Fix:** let failures propagate to a configured retry/DLT (see P1-13), store
  `orgId`/`assetId`/`startTime`/`endTime` in metadata, and use those fields when returning search
  results. Add a duplicate-ingestion test.

### P1-15. AI embeddings require an undeclared host-only Ollama

- **Where:** `ai_service/.../config/AIConfig.java:24-38` (`http://host.docker.internal:11434`),
  `docker-compose.yml:390-406` (no `extra_hosts` or Ollama service)
- **Problem:** the embedding model points at `host.docker.internal`, which is not resolvable by
  default on Linux Docker. No Ollama service is started in Compose, and the container has no
  restart policy. Fresh deployments cannot ingest or query.
- **Example:** `docker compose up ai-service` on Linux; the first transcript fails with a
  connection error to `host.docker.internal:11434`.
- **Fix:** make the base URL configurable, add either an Ollama service on `app-net` or
  `extra_hosts: ["host.docker.internal:host-gateway"]`, add a startup readiness check, and set
  `restart: unless-stopped`.

### P1-16. Live-to-VOD conversion is a stub and its event is not wired

- **Where:** `asset_onboarding/.../workers/LiveToVODWorker.java:18-21` (empty),
  `asset_onboarding/.../contoller/LiveController.java:149` (converted event commented),
  `event_service/.../handlers/live/LiveConvertedEventHandler.java:15` (no `@Component`)
- **Problem:** the worker does nothing, `LIVE_CONVERTED` is never emitted, and the handler is not
  a Spring bean. Platforms cannot subscribe to or receive a converted-recording event.
- **Example:** end a live stream and wait for a `live.converted` webhook. Nothing is sent, and the
  UI has no way to distinguish a processing recording from a finished VOD.
- **Fix:** implement conversion (or explicitly call the existing playlist generation), publish one
  idempotent `LIVE_CONVERTED` event after the playlist is stored, annotate the handler, and add a
  contract test with the event-service validator.

### P1-17. `@Async` segment persistence is actually synchronous

- **Where:** `asset_onboarding/.../listeners/SegmentMessageListener.java:27-38`,
  `asset_onboarding/.../AssetOnboardingApplication.java` (no `@EnableAsync`)
- **Problem:** `saveAsync` is called from the same bean and there is no `@EnableAsync`, so Spring
  ignores the annotation and the Kafka consumer performs all DB writes inline. The method name and
  comments imply a background path that does not exist; any future enabling of async would also
  lose exceptions because the call is self-invoked.
- **Example:** slow the database; the segment-update consumer blocks and Kafka lag grows because
  every save is synchronous. If async is later enabled, a failed save becomes an unobserved
  `CompletableFuture` exception.
- **Fix:** move the async method to a separate bean, enable `@EnableAsync` with a bounded executor,
  and attach an exception handler that retries or sends to the dead-letter path. If synchronous is
  intended, remove `@Async` and make the behavior explicit.

### P1-18. Live watcher shuts down its executor before draining final segments

- **Where:** `live_stream_worker/.../services/HlsDirectoryWatcher.java:99-111` (`stop()` calls
  `executor.shutdown()`), `193-207` (`finally` calls `drainRemainingFiles()`)
- **Problem:** after shutdown, `processSegment` submits new tasks to an executor that rejects new
  work. The final `.ts` files are not uploaded, and the rejection can prevent
  `completionFuture.complete` from running. The last seconds of every live recording can be lost.
- **Example:** stop a live stream and compare the S3 segment count with the local output directory;
  the final one or more segments are missing. The log may show a `RejectedExecutionException`.
- **Fix:** mirror the VOD watcher: stop accepting new watch events, drain the queue, wait for the
  executor, then shut it down and complete the future. Cover stop/drain with a unit test.

### P1-19. Audio watcher can hang forever on a zero-byte chunk

- **Where:** `vod_transcoding_worker/.../services/AudioChunksWatcher.java:230-237`
  (`waitUntilWritten` has no timeout)
- **Problem:** the watcher thread blocks until the file size is greater than zero. If FFmpeg
  crashes or leaves a truncated empty chunk, the thread never observes `stop()`, the completion
  future never completes, and the RabbitMQ job is never ACKed.
- **Example:** kill FFmpeg while it is creating an audio chunk. The VOD job stays unacked; after
  a worker restart it is redelivered and can hang again.
- **Fix:** add a bounded timeout with a clear failure, check `running` inside the wait loop, and
  treat a zero-byte chunk as a terminal job failure that publishes a failure event.

---

## P2 — hardening, incomplete features, and developer experience

| ID | Issue | Where | Example | Fix |
| --- | --- | --- | --- | --- |
| P2-1 | Signed-cookie domain is the literal placeholder | `asset_onboarding/.../config/SignedCookieDeliverySecurityConfig.java:30,137` | Enable cookie delivery; the browser rejects `Domain=${app.domain.name}` and never stores the cookie. | Inject `app.domain.name` with `@Value`; leave domain unset for host-only cookies when blank. |
| P2-2 | Thumbnail flow has no completion or persistence | `asset_onboarding/.../contoller/MediaController.java:161-168`, `.../strategies/asset/ThumbnailAssetCreation.java:36` | `PUT /v1/media/{id}/thumbnail` returns a presigned URL, but uploading it never updates `Media`; a filename without a dot also throws `ArrayIndexOutOfBoundsException`. | Add a thumbnail asset completion handler, a `thumbnailUrl`/asset reference on `Media`, and parse the extension safely. |
| P2-3 | Asset key-generation failure is swallowed | `asset_onboarding/.../AssetCreationStrategy.java:26-38` | The key service is unavailable; asset creation succeeds without an AES key, then `startLive`/finish throws later with a misleading error. | Fail asset creation (or mark it failed) if the secured asset cannot get a key; log the cause and retry. |
| P2-4 | Missing/invalid media IDs return 500 | `asset_onboarding/.../contoller/MediaController.java:106-112`, `.../mapper/MediaMapper.java` | `GET /v1/media/00000000-0000-0000-0000-000000000000` dereferences a null `Media` and returns 500 instead of 404. | Null-check before mapping and throw `EntityNotFoundException`; add controller tests for unknown IDs. |
| P2-5 | Pagination response omits the current page | `asset_onboarding/.../contoller/MediaController.java:143-149` | `GET /v1/media?page=2` returns `page` as null/0, so the SDK cannot compute the next page. | Add `.page(page)` to `PageResponseDTO` and test page/hasNext/hasPrevious. |
| P2-6 | SDK `getAll` ignores page, limit, and filters | `sdk-js-server/src/core/StreamOpsClient.ts:28-31` | `client.getAll(2, 50)` calls `get("")` and returns the default first page. | Build a query string from all arguments and add a Vitest/HTTP mock test. |
| P2-7 | VOD `start` offset is ignored | `asset_onboarding/.../services/WatchService.java:18-41` | `GET /v1/watch/{id}?start=60000` calls `getPlaylist(-1, media)`, so playback always starts at zero. | Pass `start` through playlist generation or document that seeking is client-side; add a start-offset test. |
| P2-8 | Redis segment clear uses the wrong key | `asset_onboarding/.../services/RedisSegmentKVService.java:39-43` | `clear(assetId)` deletes `stream:{assetId}:segments`, but segments are stored under `stream:{assetId}:segments:{resolution}`. Stale segments survive. | Delete all resolution keys or use a set/scan; add a test that clears every variant. |
| P2-9 | Audio chunk timestamps are index-derived | `vod_transcoding_worker/.../AudioChunkEventFactory.java` (index * `segmentDuration`) | If FFmpeg output drifts, captions and AI citations point a few seconds off. | Use the chunk's actual start/end from FFmpeg or probe the file; store both in the event. |
| P2-10 | Live segment factory can return null | `live_stream_worker/.../SegmentEventFactory.java:55-95`, `.../services/HlsDirectoryWatcher.java:129` | An unknown/partial `.ts` path makes `generate` return null; the watcher calls `sendEvent(null)` and leaves the file behind. | Handle null explicitly, retry or quarantine the file, and never call the producer with null. |
| P2-11 | Moderation status is not persisted consistently | `asset_onboarding/.../listeners/moderation/ModerationUpdateListener.java:45`, `.../StaticModerationUpdateHandler.java:110-111` | A rejected VOD is `active=false` but its status remains `PROCESSING`; the API cannot show a clean `BLOCKED` state. | Save the resulting status in one transaction and add a `BLOCKED`/`UNDER_REVIEW` state. |
| P2-12 | Flagged content is transcoded and published | `asset_onboarding/.../listeners/moderation/StaticModerationUpdateHandler.java:63-95`, `.../actions/ReviewAction.java:13` | Moderation returns `flagged` (not rejected); the handler still enqueues transcoding and the media becomes `READY` while review is pending. | Decide policy explicitly: hold flagged media until manual approval or mark it non-playable; implement the `ReviewAction` TODO. |
| P2-13 | Moderation action factory has a duplicate fallback and can return null | `asset_onboarding/.../listeners/moderation/actions/ModerationActionFactory.java:17-19` | An unknown moderation status returns null and the listener NPEs. | Replace the duplicate stream with an explicit `switch`/throw `IllegalArgumentException`. |
| P2-14 | Kafka finish listener dereferences a missing media | `asset_onboarding/.../listeners/media/MediaTranscodingFinishListener.java:26-32` | A finish event for a deleted media throws NPE; the consumer retries and then silently drops the event with no DLT record. | Null-check, log, and ACK/drop the event deliberately (or route to DLT). |
| P2-15 | Secrets are printed to logs or exposed by `toString` | `vod_transcoding_worker/.../config/S3Config.java:18-19`, `vod_transcoding_worker/.../dtos/TranscodingJob.java:61-68`, `rtmp_server/src/index.js:87` | A worker startup log includes the AWS secret; `TranscodingJob.toString()` includes the encryption key, so adding a job log leaks it; RabbitMQ logs include the password in the URL. | Remove secret-bearing log statements, redact `TranscodingJob.toString`, redact URLs, and use structured logging with secret filters. |
| P2-16 | rtmp-server mounts the Docker socket without using it | `docker-compose.yml:417` | A compromised rtmp-server can control the host Docker daemon even though the current code uses the worker registry, not `dockerode`. | Remove the mount and the unused dependency; if a future feature needs it, use a narrow API/proxy. |
| P2-17 | Open-route matching uses substring `contains` | `api_gateway/.../config/RouteValidator.java:28-31` | A path such as `/api/user/v1/auth/login-anything` matches the open login prefix and skips gateway authentication. | Match exact paths or use anchored regex/path templates. |
| P2-18 | AI query has no relevance floor or prompt boundary | `ai_service/.../services/QueryService.java:28-50` | A query with no relevant content still returns five chunks, and transcript text is concatenated directly into the prompt, allowing prompt injection. | Add `minScore`, cap context by tokens, delimit quoted context, and reject/abstain below a threshold. |
| P2-19 | AI service is not part of the root Maven build | `pom.xml` `<modules>` | `mvn test` at the repository root never compiles `ai_service`; breakage is only found in its Docker build. | Add the module or add a separate CI job with the same build/test gate. |
| P2-20 | `MediaService.delete` leaves storage and derived rows behind | `asset_onboarding/.../services/MediaService.java:78-87` | Deleting a media only flips `active=false`; S3 objects, assets, segments, and embeddings remain and still count toward storage. | Add a soft-delete cleanup job with retention, and delete/anonymize AI embeddings and delivery tokens. |
| P2-21 | Empty `EmbeddingService` and stale TODO blocks remain | `ai_service/.../embedding/EmbeddingService.java:14-17`, `asset_onboarding/.../workers/PlaylistGeneratorWorker.java:55` | The bean does nothing but looks callable; the playlist worker still carries an outdated TODO. | Delete the stub or implement it, and remove the stale TODO. |
| P2-22 | CORS is hardcoded to `localhost` | `asset_onboarding/.../config/Global.java:10-12` | A browser app on a real domain is blocked in production. | Drive allowed origins from configuration and keep a dev default. |
| P2-23 | SDK starts an upload with POST, but the API expects PUT | `sdk-js-server/src/core/StreamOpsClient.ts:36-38`, `asset_onboarding/.../contoller/MediaController.java:178` | `client.startVideoUpload(...)` calls `POST /v1/media/{id}/video`; the controller only has `@PutMapping`, so the SDK receives `405 Method Not Allowed`. | Change the SDK call to `put` (or add a POST alias if backward compatibility is required) and add a contract test for each SDK method. |
| P2-24 | Silent videos never publish a transcription completion | `transcriber_worker/src/main.py:155-171` (`finalize_captions` returns early when there are no cues) | Upload a video with no speech; no caption completion event is published, so the platform cannot distinguish "no speech" from "still processing". | Publish a completion event with empty caption artifacts (or an explicit `no_speech` status) and make the asset-onboarding consumer idempotent. |
| P2-25 | S3 clients force plain HTTP and a hardcoded region | `vod_transcoding_worker/.../config/S3Config.java:21-25` | In a non-dev environment, signed S3 requests are sent over HTTP and the region is fixed; some buckets reject the request and traffic is unencrypted. | Use HTTPS and `AWS_REGION` (or the default provider chain); add a config test for the endpoint/region. |

---

## Suggested fix order

### Milestone 1 — close the security and tenancy holes (P0-1 to P0-3; P0-10 for key delivery)

1. Move JWT secrets out of source, rotate, and add a startup check.
2. Make `/watch` token-only and strip/overwrite `X-ASSET-ID` at the gateway.
3. Add org predicates to every media query and every AI query.
4. Add tests: forged token, missing token, cross-org list/get/delete, cross-org AI query.

Do not expose playback to real tenants until this milestone is complete.

### Milestone 2 — make VOD complete reliably (P0-6 to P0-10, P1-10 to P1-14)

1. Enable moderation and define the failure path.
2. Observe the whole transcode future, implement the failure listener, and add a dead-letter path.
3. Treat partial rendition success as failure and gate finish on segment persistence.
4. Fix encrypted key delivery and the refresh endpoint.
5. Add a full integration test: upload -> transcode -> playlists -> play -> captions -> failure case.

### Milestone 3 — make live complete reliably (P0-4, P0-5, P1-1/P1-3/P1-5 to P1-9, P1-16 to P1-19)

1. Fix the end call and idempotent start/reconnect.
2. Implement live moderation and the `block-media` path.
3. Fix the variant/catch-up queries, encryption, retry queue, and completion event.
4. Make the finished recording playable and emit `LIVE_CONVERTED`.
5. Add a full live test: publish -> variants -> catch-up -> block -> end -> VOD playback.

### Milestone 4 — hardening and product gaps (P2)

Use the P2 table as the backlog after the two core pipelines are green. The highest-value P2s are
the signed-cookie domain, the thumbnail completion flow, Kafka secret redaction, and the SDK
pagination bug.

---

## Test checklist for the fixes

- [ ] Forged JWT with the old repo key is rejected by gateway and asset-onboarding.
- [ ] `/watch` without a token returns 401; a token for asset A cannot watch media B or another org.
- [ ] Media list/get/delete/token endpoints never return another org's rows.
- [ ] AI query with another org's `mediaId` returns 403/404, not a transcript answer.
- [ ] Upload with moderation enabled reaches `READY` (worker enabled) and reaches `FAILED` when the
      transcoder is killed.
- [ ] A failed rendition never produces a `READY` media with a missing variant.
- [ ] Playlist generation waits for all segment rows; the generated variant playlists are non-empty.
- [ ] Encrypted VOD key URL is public/configurable and playable by a standard HLS client.
- [ ] Live reconnect reuses the same asset; stop sends the push key and ends the media.
- [ ] Live moderation blocks an active publisher and rejects a reconnect after restart.
- [ ] Live catch-up with `start` returns only the requested window and never 500s on an empty list.
- [ ] Live variants contain `EXT-X-KEY` and are playable after the stream ends.
- [ ] A transient live job failure returns to the real queue; terminal failures emit a failure event.
- [ ] Upload pause/resume and multipart finalization are idempotent under retry.
- [ ] Kafka poison messages reach a dead-letter topic without blocking later partitions.
