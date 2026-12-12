# VOD Flow

This document traces how a **non-live, static video** travels through the
system: from platform API calls and direct S3 upload, through optional
moderation, transcoding, HLS playlist generation, transcription, event
notifications, up to secured playback.

All names below come from the current implementation. Service and queue names
are the ones used in [`docker-compose.yml`](../docker-compose.yml).

## End-to-end map

```mermaid
flowchart TD
    SDK[Platform or SDK backend]
    Player[End user video player]

    GW[API Gateway :8001]

    subgraph AO[asset-onboarding service]
        MC[MediaController]
        FC[FileUploadController]
        WC[WatchController]
        KS[KeyServer]
        KC[Kafka consumers]
        PLG[Playlist generator worker]
        LISTEN[VideoUploadHandler and listeners]
    end

    DB[(PostgreSQL vsnt_assets)]
    S3RAW[(S3 raw bucket)]
    S3SEC[(S3 transcoded bucket)]
    CDN[CloudFront CDN]

    RMQ[(RabbitMQ)]
    KFK[(Kafka)]

    MOD[Moderation worker]
    VOD[VOD transcoding worker]
    TR[Transcriber worker]
    AI[AI service]
    VDB[(pgvector)]
    EVT[Event service]

    SDK -->|create media| GW
    SDK -->|start video upload| GW
    SDK -->|chunk upload and finalize| GW
    GW --> MC
    GW --> FC
    MC --> S3RAW
    FC --> S3RAW
    LISTEN --> DB
    LISTEN --> RMQ
    LISTEN --> KFK

    S3RAW -->|presigned part URLs| SDK

    LISTEN -->|transcoding_jobs| RMQ
    LISTEN -->|moderation_jobs| RMQ
    RMQ --> MOD
    RMQ --> VOD
    MOD -->|media-moderation-update| KFK
    KFK --> KC
    KC --> LISTEN

    VOD -->|HLS segments and audio chunks| S3SEC
    VOD -->|asset-transcoding-updates| KFK
    VOD -->|transcription-jobs| RMQ
    VOD -->|asset-transcoding-finish| KFK
    VOD -->|asset-updates| KFK
    VOD -->|finalize caption job with presigned PUT URLs| RMQ
    RMQ --> TR
    TR -->|transcript chunks| S3SEC
    TR -->|transcript-event| KFK
    TR -->|caption bundle via presigned PUT| S3SEC
    TR -->|transcription-completed| KFK
    KFK --> AI
    KFK --> KC
    AI --> VDB

    KC --> PLG
    PLG -->|variant and master playlists| S3SEC
    PLG --> DB

    KFK --> EVT
    EVT -->|webhooks and SSE| SDK

    S3SEC --> CDN
    SDK -->|generate tokens| GW
    Player -->|watch media| GW
    GW --> WC
    GW --> KS
    WC --> DB
    CDN -->|master and variant playlists| Player
    CDN -->|WebVTT subtitle playlist and cues| Player
    Player -->|segment and key requests| CDN
    KS -->|AES-128 key from secure bucket| Player
```

## 1. Control plane, upload and finalize

```mermaid
sequenceDiagram
    participant SDK as Platform or SDK backend
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant S3 as S3 raw bucket
    participant DB as PostgreSQL
    participant KFK as Kafka
    participant EVT as Event service

    SDK->>GW: POST /api/asset_onboarding/v1/media
    GW->>AO: create media
    AO->>DB: Save Media status CREATED and generate push key
    AO-->>SDK: mediaId

    SDK->>GW: PUT /v1/media/mediaId/video
    GW->>AO: startUploadVideo
    AO->>DB: Save Asset status INITIATED
    AO->>S3: Start S3 multipart upload and generate AES-128 key
    AO->>S3: Upload key to secure bucket under keys/assetId
    AO-->>SDK: assetId, uploadId, object key, pushKey

    loop For each part
        SDK->>GW: POST /v1/file/upload-chunk
        GW->>AO: request presigned part URL
        AO-->>SDK: presigned S3 URL
        SDK->>S3: PUT part directly to S3
    end

    SDK->>GW: POST /v1/file/complete-upload
    GW->>AO: finishUpload with etag map
    AO->>DB: Mark Asset COMPLETED
    AO->>S3: Complete multipart upload
    AO->>AO: AssetUploadFinishListener selects VideoUploadHandler
    AO->>DB: Media status PROCESSING
    AO->>KFK: media-updates MEDIA_PROCESSING
    KFK->>EVT: MEDIA_PROCESSING event
    EVT-->>SDK: Webhook and SSE notification
```

`POST /v1/file/**` and `POST /v1/live/**` are open routes at the gateway, but
each upload call still requires the `X-PUSH-KEY` header, validated by
`AuthorisationService.canPush`.

## 2. Moderation branch and transcoding

```mermaid
flowchart TD
    FIN[complete-upload handled by VideoUploadHandler]
    SETP[Media status PROCESSING and media-updates MEDIA_PROCESSING]
    CHECK{Moderation enabled?}

    FIN --> SETP --> CHECK

    CHECK -->|no| JOB[Send TranscodingJob to transcoding_jobs]
    CHECK -->|yes| MJOB[Send ModerationJob to moderation_jobs]

    MJOB --> MW[Moderation worker runs NSFW, violence and hate analysis]
    MW --> KUP[Kafka media-moderation-update]
    KUP --> ML[ModerationUpdateListener]
    ML --> ACT{Moderation status}

    ACT -->|APPROVED| APPROVE[SafeAction keeps status and fetches AES key]
    ACT -->|FLAGGED| REVIEW[ReviewAction plus MediaUnderReviewEvent]
    ACT -->|REJECTED| VIOL[ViolationAction increments counter in Redis]
    VIOL -->|counter above 2| BLOCK[Block media and emit MediaBlockedEvent]
    VIOL -->|counter at or below 2| KEEP[Media stays PROCESSING]
    REVIEW --> APPROVE

    APPROVE --> JOB
    JOB --> RMQ[(RabbitMQ transcoding_jobs)]
    RMQ --> VODW[VOD transcoding worker]

    subgraph FFMPEG[VOD transcoding worker internals]
        PRESIGN[Generate presigned URL for raw object]
        TRANSCODE[FFmpeg filter_complex to 360p, 480p, 720p, 1080p]
        AUDIO[FFmpeg segment audio to mp3 chunks of 15 seconds]
        HLSWATCH[HlsDirectoryWatcher uploads each ts segment]
        AUDIOWATCH[AudioChunksWatcher uploads each mp3 chunk]
        PRESIGN --> TRANSCODE --> HLSWATCH
        PRESIGN --> AUDIO --> AUDIOWATCH
    end

    VODW --> FFMPEG
    HLSWATCH -->|asset-transcoding-updates| KUPD[Kafka asset-transcoding-updates]
    KUPD --> KC[asset-onboarding Kafka consumer]
    KC --> SAVE[SegmentService saves TranscodedSegment rows in PostgreSQL]
    AUDIOWATCH -->|transcription-jobs| TQ[(RabbitMQ transcription-jobs)]
```

Notes on the transcoding worker:

- Variant folders `0`, `1`, `2`, `3` map to `360p`, `480p`, `720p`, `1080p`.
- Each video segment is AES-128 encrypted using the key info file built from the
  asset key downloaded from the key server.
- Segments are uploaded to the transcoded bucket under
  `transcoded/<assetId>/<resolution>/segmentNNN.ts` and the emitted event carries
  the CDN URL for the segment.
- Audio chunks are uploaded under `transcoded/<assetId>/audio/` and published as
  `TranscriptionJob` messages.
- Once every chunk has been published, the worker sends a finalize
  `TranscriptionJob` containing `totalChunks` and presigned PUT URLs for
  `transcoded/<assetId>/subtitles/en/captions.{srt,vtt,m3u8}`.

## 3. Finish, playlist generation and publish

```mermaid
sequenceDiagram
    participant VOD as VOD transcoding worker
    participant KFK as Kafka
    participant AO as asset-onboarding
    participant PLG as PlaylistGeneratorWorker
    participant S3 as S3 transcoded bucket
    participant DB as PostgreSQL
    participant EVT as Event service
    participant SDK as Platform or SDK backend

    VOD->>KFK: asset-transcoding-finish with mediaId
    KFK->>AO: MediaTranscodingFinishListener
    AO->>AO: StaticMediaTranscodingFinishHandler

    par Variant playlists in parallel
        PLG->>DB: Read segments for 360p
        PLG->>S3: Upload 360p index m3u8
    and
        PLG->>DB: Read segments for 480p
        PLG->>S3: Upload 480p index m3u8
    and
        PLG->>DB: Read segments for 720p
        PLG->>S3: Upload 720p index m3u8
    and
        PLG->>DB: Read segments for 1080p
        PLG->>S3: Upload 1080p index m3u8
    end

    PLG->>S3: Upload master m3u8 referencing all variants and the subtitle group
    AO->>DB: Media status READY and Asset cdnURL set to master playlist
    AO->>KFK: media-updates MEDIA_PUBLISHED
    KFK->>EVT: MEDIA_PUBLISHED event
    EVT-->>SDK: Webhook and SSE notification

    VOD->>KFK: asset-updates ASSET_TRANSCODING_COMPLETED
    KFK->>EVT: Transcoding completed event
    EVT-->>SDK: SSE notification

    Note over VOD,EVT: On repeated failure the worker emits asset-transcoding-fail and asset-updates failure events
```

## 4. Transcription and search indexing

```mermaid
sequenceDiagram
    participant VOD as VOD transcoding worker
    participant RMQ as RabbitMQ transcription-jobs
    participant TR as Transcriber worker
    participant CDN as Audio chunk CDN URL
    participant S3 as S3 transcoded bucket
    participant KFK as Kafka
    participant AI as AI service
    participant AO as asset-onboarding
    participant VDB as pgvector

    VOD->>RMQ: TranscriptionJob per audio chunk
    RMQ->>TR: Consume chunk job
    TR->>CDN: Download audio chunk
    TR->>TR: Run Whisper transcription
    TR->>S3: Save transcripts/assetId/chunk_N.json
    TR->>KFK: Publish TranscriptEvent on transcript-event
    KFK->>AI: KafkaListener on transcript-event
    AI->>VDB: Store embeddings for transcript text

    VOD->>RMQ: Finalize job, totalChunks plus presigned PUT URLs
    RMQ->>TR: Consume finalize job
    TR->>S3: Read chunk_N.json until totalChunks are present
    TR->>TR: Merge cues and build SRT, WebVTT and HLS playlist
    TR->>S3: PUT subtitles/en/captions.srt, captions.vtt, captions.m3u8
    TR->>KFK: Publish transcription-completed with S3 keys
    KFK->>AO: TranscriptionCompletedListener
    AO->>AO: Store caption URLs and language on Media
```

Caption artifacts use deterministic keys, so the VOD worker can presign all
three PUTs when the finalize job is created even though the files do not exist
yet; each chunk job carries the CDN URL of its audio chunk. The completion
event publishes S3 keys rather than URLs; asset-onboarding prefixes
them with `CDN_RESOURCE_URL`, so a producer cannot inject an arbitrary URL.
Media still becomes `READY` as soon as transcoding finishes, so captions appear
asynchronously a little later.

## 5. Playback of a ready VOD asset

```mermaid
sequenceDiagram
    participant SDK as Platform or SDK backend
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant Player as End user player
    participant CDN as CloudFront CDN
    participant KS as KeyServer

    SDK->>GW: GET /v1/media/mediaId/generate-tokens
    GW->>AO: generateTokens for userId
    AO-->>SDK: access token and refresh token

    Player->>GW: GET /v1/watch/mediaId with X-ACCESS-TOKEN and X-ASSET-ID
    GW->>AO: WatchController
    AO->>AO: WatchService returns asset cdnURL master playlist
    AO-->>Player: Playlist location and delivery cookies
    Player->>CDN: GET master m3u8
    CDN-->>Player: Variant playlist URLs and EXT-X-MEDIA subtitle group
    Player->>CDN: GET variant m3u8
    CDN-->>Player: Segment URLs and AES key URI
    Player->>CDN: GET subtitles/en/captions.m3u8 and captions.vtt when captions are enabled
    CDN-->>Player: WebVTT cues

    Player->>GW: GET /v1/key/mediaId/assetId with X-ASSET-ID
    GW->>KS: KeyServer
    KS->>AO: Fetch asset AES key from secure bucket through CloudFront
    KS-->>Player: AES-128 key bytes

    Player->>CDN: GET encrypted ts segments
    CDN-->>Player: Encrypted segments
    Player->>Player: Decrypt with AES-128 key and play
```

For VOD, `WatchService.watch` returns the stored master playlist URL for
`AssetType.VIDEO`. The response is produced by the active
`DeliverySecurityConfig`: the default profile returns a redirect or JSON URL,
while the signed-cookie profile additionally attaches the CloudFront signed
cookies. The JSON body also includes `captionsUrl` (the HLS subtitle playlist)
and `captionsSrtUrl` (the downloadable SRT) once transcription has completed;
both are `null` until then.

The master playlist always contains an `EXT-X-MEDIA:TYPE=SUBTITLES` entry with
`DEFAULT=NO`, pointing at the deterministic
`transcoded/<assetId>/subtitles/en/captions.m3u8` URL. Players discover the
caption rendition from the master, so no separate `<track>` element is needed
for HLS playback.

## Media status transitions for VOD

```mermaid
stateDiagram-v2
    [*] --> CREATED: create media
    CREATED --> PROCESSING: upload finalized
    PROCESSING --> READY: transcoding finished and playlists generated
    PROCESSING --> BLOCKED: moderation rejected and violation threshold crossed
    PROCESSING --> FAILED: transcoding failed after retries
    READY --> BLOCKED: blocked by moderation or API
    READY --> [*]: deleted, active set to false
    CREATED --> [*]: deleted, active set to false
```

## Message reference for the VOD path

| Transport | Name | Producer | Consumer |
| --- | --- | --- | --- |
| RabbitMQ | `transcoding_jobs` | asset-onboarding `TranscodingJobMessageProducer` | VOD transcoding worker |
| RabbitMQ | `moderation_jobs` | asset-onboarding `ModerationJobProducer` | Moderation worker |
| RabbitMQ | `transcription-jobs` | VOD worker `TranscriptionJobProducer` | Transcriber worker |
| Kafka | `asset-transcoding-updates` | VOD worker `SegmentEventProducer` | asset-onboarding `KafkaConsumer` |
| Kafka | `asset-transcoding-finish` | VOD worker | asset-onboarding `MediaTranscodingFinishListener` |
| Kafka | `asset-transcoding-fail` | VOD worker | asset-onboarding `TranscodingFailedListener` |
| Kafka | `asset-updates` | VOD worker | Event service |
| Kafka | `media-updates` | asset-onboarding `MediaUpdateProducer` | Event service |
| Kafka | `media-moderation-update` | Moderation worker | asset-onboarding `ModerationUpdateListener` |
| Kafka | `transcript-event` | Transcriber worker | AI service |
| Kafka | `transcription-completed` | Transcriber worker | asset-onboarding `TranscriptionCompletedListener` |
| Kafka | `block-media` | asset-onboarding `MediaBlockedProducer` | RTMP server, live only |

## Code map

| Stage | Key classes |
| --- | --- |
| Create media | `MediaController`, `MediaService`, `MediaPushKey` |
| Start and finish upload | `MediaController.startUploadVideo`, `FileUploadController`, `UploadService`, `StaticVideoAssetCreation` |
| Upload handler and branches | `AssetUploadFinishListener`, `VideoUploadHandler` |
| Moderation handling | `ModerationUpdateListener`, `StaticModerationUpdateHandler`, `SafeAction`, `ReviewAction`, `ViolationAction` |
| Transcoding worker | `vod_transcoding_worker App`, `VideoTranscoder`, `FFMPEGConfigVODEncrypted`, `HlsDirectoryWatcher`, `AudioChunksWatcher`, `SegmentEventFactory`, `SegmentEventProducer` |
| Segment persistence | `asset_onboarding KafkaConsumer`, `SegmentMessageListener`, `SegmentService`, `TranscodedSegmentRepository` |
| Finish and playlists | `MediaTranscodingFinishListener`, `StaticMediaTranscodingFinishHandler`, `PlaylistGeneratorWorker`, `SinglePlaylistGenerationStrategy` |
| Transcription | `transcriber_worker main`, `WhisperService`, `TranscriptProducer`, `caption_generator`, `ai_service KafkaConsumer`, `EmbeddingService` |
| Captions | `AudioChunksWatcher` chunk counter, `TranscriptionJob` finalize fields, `TranscriptionCompletedEvent`, `TranscriptionCompletedListener` |
| Notifications | `Event service KafkaConsumers`, media and asset event handlers, `NotificationProducer`, `WebhookWorker` |
| Playback | `WatchController`, `WatchService`, `SegmentService`, `DeliverySecurityConfig`, `KeyServer` |

## Implementation notes

These are behaviours visible in the current code that are worth knowing when
reading the diagram:

- `VideoTranscoder.runAllAsync` combines FFmpeg results with `anyMatch`, so a
  partial success can be reported as success.
- The `TranscodingJob` produced by asset-onboarding does not set `duration`, so
  the worker always computes `totalSegments` from `0`. The value is only used
  for logging today.
- Variant playlists write an AES key URI pointing at
  `http://localhost:8001/api/asset_onboarding/v1/key/...`, which is a
  development host rather than a configurable CDN or gateway host.
- The transcoder retries a job up to three times by republishing the message
  with an `x-retry-count` header, then emits failure events.
- `TranscodingFailedListener` currently does not update media status, so the
  `FAILED` transition exists in the domain model but is not applied there.
- The moderation worker is commented out in the root Compose file, so the
  moderation branch is only active when that service is enabled separately.
- Caption output keys are deterministic, so the master playlist points at
  `captions.m3u8` before the transcriber creates it. `DEFAULT=NO` prevents
  players from eagerly fetching a missing subtitle rendition.
- Captions inherit the video's CloudFront delivery protection (signed cookies
  when enabled). The SRT download is the same artifact and is not separately
  authorised.
