# AI Roadmap / TODO

Goal: turn the existing transcription + moderation + pgvector work into **AI features that
platforms can call as APIs**, without making them own models, workers, or storage.

Guiding rules:

- AI runs **asynchronously after transcoding**. Never block `MediaStatus.READY`, playlist
  generation, or playback on an AI call.
- Prefer **local models first** (Whisper, CLIP, Detoxify) and use Gemini only for text-level
  reasoning. Every LLM call must be attributable to an org and a quota.
- Store **inputs and outputs** (`aiVersion`, `model`, `provider`, `confidence`, `cost`) so
  results are reproducible and re-runnable.
- Tenancy comes from the gateway-injected `X-Org-Id` (`api_gateway/.../ApiKeyAuthenticationFilter.java`),
  never from a request body or a guessed media id.

Status legend: `[ ]` todo, `[~]` in progress, `[x]` done.

---

## 0. Where we are today

| Capability | Location | State |
| --- | --- | --- |
| Per-media transcript RAG | `ai_service/.../config/KafkaConsumer.java`, `services/QueryService.java`, `controllers/QueryController.java` | Works, demo-grade |
| Vector store | `ai_service/.../config/AIConfig.java` (pgvector, 384 dims, `document_embeddings`) | Works, not multi-tenant |
| Embeddings | `AIConfig.embeddingModel()` → Ollama `nomic-embed-text` on `host.docker.internal:11434` | Local-dev only |
| Chat model | `AIConfig.chatModel()` → Gemini 2.5 Flash | Works |
| Captions | `transcriber_worker` + `plans/transcription.md` | Implemented (SRT/VTT/HLS) |
| NSFW/violence/hate moderation | `moderation_worker/app/**` | Built, disabled in compose |
| Gateway AI route | `api_gateway/src/main/resources/application.properties` (`/api/ai/**`) | Routed and API-key protected |
| SDK | `sdk-js-server/src/core/StreamOpsClient.ts`, `src/types/types.ts` | No AI methods |

Known gaps this plan fixes:

- `KafkaConsumer` drops `assetId`, `startTime`, `endTime` from `TranscriptEvent`, so search can
  never deep-link to a moment.
- `QueryService` filters only by `mediaId` and has no `minScore`/`maxResults`, so it always returns
  a top-5 answer and is not org-safe.
- `Media` has no `title`, `description`, or `tags`; the catalog is not searchable by text.
- Thumbnails are manual (`MediaController.updateThumbnail` only issues a presigned upload).
- Live moderation is not wired end to end: `LiveController.startLive` never enqueues a moderation
  job, `JobProcessor` ignores the `moderation` flag, and `MediaBlockedProducer.send` is an empty
  stub while `rtmp_server` listens on `block-media`.
- There is no playback telemetry, so recommendations are not yet meaningful.

---

## 1. P0 — Foundation (blocks everything else)

### 1.1 Make embeddings org-scoped and time-aware

- [ ] Extend the ingested metadata in `ai_service/.../config/KafkaConsumer.java`:
  `orgId`, `mediaId`, `assetId`, `startTime`, `endTime`, `language`, `chunkNumber`, `aiVersion`.
- [ ] Resolve `orgId` server-side. Two options, pick one:
  - join `mediaId` against asset-onboarding via an internal endpoint, or
  - have `TranscriptEvent` carry `orgId` from the transcriber (preferred; one less call per chunk).
- [ ] Keep `startTime`/`endTime` as numeric metadata so range filters and citations work.
- [ ] Add a `Document`-level summary embedding per media (title, description, tags, full transcript
  summary) in addition to per-chunk embeddings.
- [ ] Stop using `DefaultDocument` alone; use `TextSegment` with metadata so search results can be
  mapped to `(mediaId, startTime)`.

Done when: querying a media id from org A as org B returns zero matches.

### 1.2 Fix query correctness

- [ ] In `ai_service/.../services/QueryService.java`:
  - add an `orgId` filter to `EmbeddingSearchRequest`,
  - set `maxResults` (default 8) and `minScore` (default ~0.6),
  - return structured results with `mediaId`, `startTime`, `snippet`, `score` instead of a string.
- [ ] Add citation formatting for the LLM answer (`[mediaId @ 00:04:12]`) so the API can build
  deep links.
- [ ] Guard against empty context: return "no relevant content" without calling Gemini.
- [ ] Remove the stray `System.out.println(promptWithContext)`; log at debug without transcript text.

### 1.3 Replace the developer-only embedding provider

- [ ] `AIConfig.embeddingModel()` must not depend on `host.docker.internal:11434`.
  Choose one:
  - managed embeddings (Gemini/OpenAI) with an API key env var, or
  - a bundled embedding service in compose (Ollama or TEI) on the app network.
- [ ] Record the chosen model and dimension in config; changing model/dimension requires a full
  re-index (`document_embeddings` must be recreated) — document the migration.
- [ ] Add a startup check that fails fast if the embedding provider is unreachable.

### 1.4 Tenancy and API surface

- [ ] `QueryController` reads `X-Org-Id` and passes it to `QueryService`; reject requests without it.
- [ ] Add `POST /v1/search` (catalog search) and keep `POST /v1/query` (ask one media) as separate
  endpoints with separate rate limits.
- [ ] Add request/response DTOs; do not expose LangChain types.
- [ ] Add per-org AI flags/quotas (see §4.3).
- [ ] Add tests: cross-org isolation, timestamp accuracy, empty transcript, duplicate ingestion.

### 1.5 Housekeeping

- [ ] Delete the empty `ai_service/.../embedding/EmbeddingService.java` stub or implement it.
- [ ] Add `restart: unless-stopped` to `ai-service` in `docker-compose.yml`.
- [ ] Add an index on `document_embeddings` metadata (`orgId`, `mediaId`) and an HNSW index on the
  embedding column.

**Effort: ~1 week.** Ship this before any new model work.

---

## 2. P1 — Features to build next

### 2.1 Auto metadata, tags, chapters, language

- [ ] New consumer in `ai_service` on the existing `transcription-completed` topic
  (`TranscriptionCompletedEvent` has `mediaId`, `assetId`, `vttKey`, `srtKey`, `language`).
- [ ] Load the VTT from S3 with `langchain4j-document-loader-amazon-s3`
  (already declared in `ai_service/pom.xml`, currently unused).
- [ ] Generate: `title`, `description`, `tags[]`, `chapters[{start,end,title}]`, `language`,
  `topics[]`, `sentiment` (optional). Constrain output to JSON and validate.
- [ ] Publish `media-ai-metadata` (new topic in `common-lib`) consumed by asset-onboarding.
- [ ] Schema (`asset_onboarding/.../entities/Media.java`): `title`, `description`, `tags`,
  `chaptersJson`, `aiLanguage`, `aiVersion`, `aiGenerated`.
- [ ] Extend `dtos/media/response/MediaDTO.java`, `mapper/MediaMapper.java`,
  `sdk-js-server/src/types/types.ts`, and the watch response if chapters should reach the player.
- [ ] Add `GET /v1/media/{id}/ai` and include generated fields in `GET /v1/media/{id}`.
- [ ] Emit a webhook/event (`ai.metadata.ready`) through event-service.

Done when: a fresh upload has a usable title, description, tags, and chapters without any manual
call from the platform. **Effort: small.**

### 2.2 Org-wide semantic search with timestamp deep links

- [ ] `POST /api/ai/v1/search` with `{ query, mediaIds?, from?, to?, limit? }`.
- [ ] Return `{ mediaId, startTime, endTime, snippet, score, title }`; the platform builds
  `?t=<seconds>` links.
- [ ] Search across chunk embeddings and the media summary embedding; merge and de-duplicate.
- [ ] Optional filters: language, media type (VOD/live recording), date range, tags.
- [ ] Cache frequent queries per org for a short TTL.
- [ ] Add SDK method in `StreamOpsClient.ts` and types.
- [ ] Document result shape in `docs/architecture.md` or a new `docs/ai-api.md`.

Done when: "find the part where the speaker explains pricing" returns the correct media and
timestamp across a multi-video library, scoped to one org. **Effort: small once §1 is done.**

### 2.3 Auto thumbnail and preview sprites

- [ ] Generate candidates after transcoding completes, in `vod_transcoding_worker/.../App.java`
  (ffmpeg already present) or a small Python `ai-worker`.
- [ ] Score frames for sharpness, face presence, text, and NSFW (reuse the moderation models);
  pick the best frame plus 3 alternates.
- [ ] Write `transcoded/{assetId}/thumbnails/auto.jpg` and `thumbnails/alternates/*.jpg` via the
  existing `S3Service`.
- [ ] Generate a seek-bar preview: `previews/sprite.jpg` + `previews/preview.vtt`.
- [ ] Set `Media.thumbnailAsset` only if the platform did not already upload one.
- [ ] Expose `thumbnailUrl`, `previewVttUrl`, and alternates in `MediaDTO` and the SDK.
- [ ] Add `PUT /v1/media/{id}/thumbnail/select` for choosing an alternate.

Done when: uploads get a decent thumbnail and scrub previews with no manual step. **Effort: small/medium.**

### 2.4 Highlight / clip generation

- [ ] New `clip-worker` consuming `transcription-completed` and `media-updates`.
- [ ] Moment selection: LLM over timestamped transcript + audio loudness/energy peaks; require
  start/end and a reason; enforce min/max duration and non-overlap.
- [ ] Rendering: reuse the ffmpeg ladder from `vod_transcoding_worker` and `S3Service`; support
  9:16, 1:1, and 16:9 crops.
- [ ] Persist clips as new `Media` with `parentMediaId` (new column) so they flow through the
  normal playlist pipeline (`PlaylistGeneratorWorker`).
- [ ] Publish `ai.clips.ready` and expose `GET /v1/media/{id}/clips`.
- [ ] Live: mark moments in `live_stream_worker` (segment timestamps + transcript windows) and cut
  from the recorded segments after `endLive`.
- [ ] Cost guard: one pass per media unless the platform requests more; store `aiVersion`.

Done when: a 20-minute video yields 3–5 usable clips with correct start/end times and playable HLS.
**Effort: medium/large.**

### 2.5 Live AI: captions, moderation, highlight markers

- [ ] Produce audio segments in `live_stream_worker` (alongside the video HLS variants) or tap the
  RTMP stream with a dedicated audio pipeline.
- [ ] Add a streaming ASR worker (faster-whisper + VAD) publishing WebVTT segments to S3 and a
  `live-transcript` topic; use a sliding window, not one giant file.
- [ ] Serve live captions from `asset_onboarding/.../services/SegmentService.java` (live master +
  variant playlists) and expose `captionsUrl` on the live watch response.
- [ ] Fix live moderation wiring:
  - `LiveController.startLive` should enqueue a moderation job when `moderationEnabled` is true
    (or when the org policy requires it).
  - `live_stream_worker/.../JobProcessor.java` should not ignore the `moderation` flag.
  - Implement `asset_onboarding/.../producers/MediaBlockedProducer.java` (currently a no-op) so
    `block-media` is actually published; verify `rtmp_server/src/index.js` rejects the session.
  - `LiveModerationUpdateHandler` should raise the block event based on the moderation result, not
    only when the media is already `BLOCKED`.
- [ ] Highlight markers: let moderators/streamers add a marker; store with timestamps; feed the
  clip worker after the recording is finalized.
- [ ] Add latency/lag metrics and a kill switch for live AI per org.

Done when: a live stream has captions within a few seconds and a policy violation terminates the
session without manual intervention. **Effort: medium/large.**

### 2.6 Translation and dubbing

- [ ] Translate the final VTT in `transcriber_worker` (or `ai_service`) into the platform's
  requested languages; keep the original.
- [ ] Extend `PlaylistGeneratorWorker` to emit one `EXT-X-MEDIA TYPE=SUBTITLES` group per language.
- [ ] Optional dubbing: TTS an alternate audio rendition (`EXT-X-MEDIA TYPE=AUDIO`) and reference it
  from the master playlist.
- [ ] Store `captionsUrl` per language (new `MediaCaption` table instead of scalar columns), and
  expose `captions: [{language, hls, srt}]`.
- [ ] Add `POST /v1/media/{id}/translate` with async job semantics.

Done when: one upload can expose English + Hindi captions and an optional Hindi audio track.
**Effort: medium.**

---

## 3. P2 — Bigger bets, only after telemetry

### 3.1 Recommendations / related videos

- [ ] Instrument playback first: `POST /v1/events` or a `watch-events` Kafka topic with
  `mediaId, orgId, userId, position, startedAt, endedAt, completed, device`.
- [ ] Build a co-view matrix and media embeddings; serve `GET /v1/media/{id}/related`.
- [ ] Do **not** start modeling before there is real watch data.

### 3.2 Content-aware encoding / per-title ladders

- [ ] Analyze complexity (motion, grain, scene cuts) in `vod_transcoding_worker`.
- [ ] Choose a bitrate ladder per title instead of the fixed 360/480/720/1080 ladder.
- [ ] Track CDN bytes and quality metrics to prove the saving; roll out behind a flag.

### 3.3 Copyright / audio fingerprinting

- [ ] New worker on upload finalize: extract audio fingerprint, match against a reference index,
  publish `media-rights-match`.
- [ ] Needs a rights database and a policy decision (block, monetize, notify) before coding.

### 3.4 Scene detection / ad markers

- [ ] ffmpeg scene detection plus optional SCTE-35 marker insertion for ad-supported platforms.

---

## 4. Cross-cutting architecture

### 4.1 Event contracts (new, in `common-lib`)

- [ ] `AiMetadataReadyEvent` — `mediaId`, `assetId`, `orgId`, `title`, `description`, `tags`,
  `chapters`, `language`, `aiVersion`, `model`.
- [ ] `AiClipsReadyEvent` — `mediaId`, `clips[]` (`clipMediaId`, `start`, `end`, `reason`).
- [ ] `AiIndexedEvent` — `mediaId`, `orgId`, `chunks`, `embeddingModel`, `aiVersion`.
- [ ] `AiJob` (RabbitMQ) — `mediaId`, `orgId`, `type`, `aiVersion`, plus retry header.
- [ ] Follow existing naming conventions (snake_case JSON, like `TranscriptEvent`).

### 4.2 Processing model

- [ ] Heavy work goes on RabbitMQ (`ai-jobs`) with bounded retry and a DLQ, mirroring
  `transcoding_jobs` and the `x-retry-count` pattern.
- [ ] Kafka is for fan-out/results only (`media-ai-metadata`, `ai.clips.ready`).
- [ ] Idempotency key: `(mediaId, jobType, aiVersion, model)`. Re-runs overwrite.
- [ ] Per-media concurrency limit; global concurrency via env (`MAX_CONCURRENT_AI_JOBS`).
- [ ] Provider abstraction: one interface for chat and embeddings so Gemini can be swapped for
  Ollama/OpenAI without touching features.

### 4.3 Cost, quotas, privacy

- [ ] Add `aiFeatures`, `aiMonthlyQuota`, `aiUsedThisMonth` to the organization model/service.
- [ ] Enforce quotas in `ai_service` before calling a paid provider; return a clear 402/429.
- [ ] Local-first defaults: Whisper, CLIP, Detoxify; Gemini only for summaries/search answers.
- [ ] Cache summaries and query results; deduplicate identical requests.
- [ ] Per-org opt-in for sending transcripts to a third-party LLM; retention policy and PII
  redaction before the call.

### 4.4 API, SDK, observability

- [ ] `/api/ai/**` already exists in the gateway; add OpenAPI annotations and rate limits.
- [ ] Add `StreamOpsClient.search()`, `askMedia()`, `getMetadata()`, `getClips()` and types in
  `sdk-js-server`.
- [ ] Emit webhooks through event-service for `ai.metadata.ready`, `ai.clips.ready`,
  `ai.search.indexed`.
- [ ] Metrics: jobs started/succeeded/failed, tokens/cost per org, latency, queue depth.
- [ ] Log ids and versions only — never transcript text in logs.

---

## 5. Suggested milestones

| Milestone | Contents | Outcome |
| --- | --- | --- |
| M1 (1–2 weeks) | §1 foundation + §2.2 search | Existing AI service becomes a safe, sellable API |
| M2 | §2.1 metadata + §2.3 thumbnails | Catalog is complete without manual work |
| M3 | §2.4 clips | Differentiating feature with a clear upsell |
| M4 | §2.5 live AI | Live reaches parity with VOD on captions/moderation |
| M5 | §2.6 translation + §3 telemetry | Internationalization and recommendations groundwork |

---

## 6. Explicitly out of scope / do not build

- A generic consumer chatbot. This is a B2B video API; features must produce artifacts or events
  that platforms can render.
- LLM moderation as the sole decision-maker. Keep thresholds, scores, and a human review path.
- Synchronous LLM calls in the watch/playback path.
- Recommendations before playback telemetry exists.
- Storing model output as the source of truth. Keep `orgId`, transcripts, and media fields
  authoritative; AI output is derived and replaceable.

---

## 7. Open decisions

1. Embedding provider: managed API vs bundled self-hosted service. Affects cost, latency, and the
   `document_embeddings` dimension.
2. Does `orgId` travel in `TranscriptEvent` (transcriber knows it) or get resolved in `ai_service`
   (extra lookup)? Prefer the former.
3. Where clips are created: direct DB write from the clip worker, or an internal asset-onboarding
   API. Prefer the internal API to keep validation in one place.
4. AI output fields on `Media` vs a separate `media_ai` table. Prefer a separate table once there
   are more than ~6 fields, so re-runs and versions are easy.
5. Webhook naming and payload versioning for `ai.*` events.
