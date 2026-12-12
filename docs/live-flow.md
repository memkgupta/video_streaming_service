# Live Flow

This document traces the live streaming path from two perspectives:

- **Streamer** — the broadcaster that pushes an RTMP stream and produces the
  live event.
- **Viewer** — the end user that consumes the live HLS output.

The two sides meet around the live worker pool, S3, Redis, and Kafka. All names
below come from the current implementation and the service wiring in
[`docker-compose.yml`](../docker-compose.yml).

## Two-perspective overview

```mermaid
flowchart TD
    subgraph Streamer[Streamer perspective]
        ENC[Encoder or OBS]
        PUSH[RTMP push with pushKey]
    end

    subgraph Ingest[rtmp-server]
        NMS[NodeMediaServer RTMP 1935]
        REG[Registry API 7001]
        BLOCK[block-media Kafka consumer]
    end

    subgraph Viewer[Viewer perspective]
        TK[Generate access tokens]
        PL[Player fetches master playlist]
        VPL[Player polls variant playlist]
        SEG[Player fetches live segments]
    end

    GW[API Gateway :8001]
    AO[asset-onboarding :8081]
    RDS[(Redis latest 10 segments per resolution)]
    DB[(PostgreSQL media and segments)]
    RMQ[(RabbitMQ live_transcoding_jobs)]
    KFK[(Kafka)]
    LW[live-stream-worker pool]
    S3[(S3 transcoded bucket)]
    CDN[CloudFront CDN]

    ENC --> PUSH --> NMS
    NMS -->|live start and end API| GW
    GW --> AO
    AO -->|LiveStartedEvent and LiveEndedEvent| KFK
    NMS -->|job with mediaId and encryptionKey| RMQ
    RMQ --> LW
    LW -->|segment ts upload| S3
    LW -->|TranscodingSegmentUpdateDTO| KFK
    KFK --> AO
    AO --> RDS
    AO --> DB
    LW -->|register, notify, heartbeat| REG
    REG -->|revoke or republish| LW
    BLOCK -->|reject session| NMS
    AO -->|block-media after moderation| BLOCK

    TK --> GW
    PL --> GW
    VPL --> GW
    GW --> AO
    AO --> RDS
    SEG --> CDN
    S3 --> CDN
```

## Streamer perspective

### 1. Prepare the live media

```mermaid
sequenceDiagram
    participant SDK as Platform or SDK backend
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant DB as PostgreSQL
    participant KFK as Kafka
    participant EVT as Event service

    SDK->>GW: POST /api/asset_onboarding/v1/media with mediaType LIVE
    GW->>AO: createMedia with API key headers
    AO->>DB: Save Media status CREATED plus push key
    AO-->>SDK: mediaId and pushKey

    SDK->>SDK: Configure encoder with rtmp URL using mediaId and pushKey
```

The streamer pushes to `rtmp://<rtmp-server>:1935/live/<mediaId>` and supplies
the push key as a stream argument such as `?pushKey=<pushKey>`.

### 2. Start the broadcast

```mermaid
sequenceDiagram
    participant ENC as Encoder
    participant NMS as rtmp-server NodeMediaServer
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant DB as PostgreSQL
    participant RMQ as RabbitMQ live_transcoding_jobs
    participant LW as live-stream-worker
    participant KFK as Kafka
    participant EVT as Event service

    ENC->>NMS: RTMP publish to live mediaId with pushKey
    NMS->>NMS: prePublish checks RabbitMQ and blocked media set
    NMS->>GW: POST /v1/live/mediaId with X-PUSH-KEY
    GW->>AO: LiveController startLive
    AO->>AO: Validate push key
    AO->>DB: Create Asset type LIVE_VIDEO and generate AES key
    AO->>DB: Set Media status LIVE
    AO->>KFK: live-updates LIVE_STARTED
    KFK->>EVT: Live started event
    EVT-->>ENC: Webhook to configured subscriptions
    AO-->>NMS: assetId, encryptionKey, moderationEnabled
    NMS->>NMS: Store mediaId to session and active job payload
    NMS->>RMQ: Publish job with jobId mediaId, assetId, encryptionKey
```

### 3. Worker pool, registry and failover

```mermaid
flowchart TD
    BOOT[live-stream-worker starts]
    REGPOST[POST register to rtmp-server registry]
    WID[Receive workerId]
    HB[Heartbeat every 5 seconds]
    CONS[RabbitMQ consumer on live_transcoding_jobs with QoS 1]
    GATE{StreamManager canConsume}
    NACK[basicNack and requeue message]
    JOB[JobProcessor processes job]
    NOTIFY[POST notify mapping streamKey to workerId]
    FFMPEG[FFmpeg pulls rtmp and writes HLS variants]
    SEGUP[HlsDirectoryWatcher uploads each ts and emits Kafka event]
    DONE[Result handling]
    ACK[basicAck on success]
    RETRY[Republish with x-retry-count]
    STOPPED[basicReject on STOPPED]
    INTER[basicNack requeue on INTERRUPTED]

    BOOT --> REGPOST --> WID --> HB --> CONS --> GATE
    GATE -->|false| NACK
    GATE -->|true| JOB --> NOTIFY --> FFMPEG --> SEGUP --> DONE
    DONE -->|SUCCESS| ACK
    DONE -->|FAILED or PARTIAL| RETRY
    DONE -->|STOPPED| STOPPED
    DONE -->|INTERRUPTED| INTER
    HB -->|registry returns 403| REVOKE[StreamManager stopConsuming and stop all FFmpeg]
    CONS -->|worker marked dead after 30 seconds| REPUB[rtmp-server republishes job payload]
    REPUB --> RMQQ[(live_transcoding_jobs)]
    RMQQ --> CONS
    STREAMPATH[(rtmp live path per mediaId)] --> FFMPEG
```

Key points:

- Each worker registers once and receives a `workerId`, then heartbeats every
  five seconds.
- The rtmp-server tracks `streamKey` to `workerId` through the `notify` call.
- If the registry rejects a heartbeat with 403, the worker is revoked and stops
  all active FFmpeg processes.
- If heartbeats stop for 30 seconds, the rtmp-server marks the worker dead,
  clears its stream mapping, and republishes the original job payload so another
  worker can pick it up.

### 4. Live segment production and hot storage

```mermaid
sequenceDiagram
    participant LW as live-stream-worker
    participant FF as FFmpeg
    participant S3 as S3 transcoded bucket
    participant KFK as Kafka asset-transcoding-updates
    participant AO as asset-onboarding
    participant RDS as Redis
    participant DB as PostgreSQL

    LW->>LW: Create variant dirs 0 1 2 3 for 360p 480p 720p 1080p
    LW->>FF: Start ABR HLS with 4 second segments
    loop Every new ts segment
        LW->>S3: Upload transcoded assetId resolution segmentNNN.ts
        LW->>KFK: TranscodingSegmentUpdateDTO with CDN URL, sequence, resolution
        LW->>LW: Delete local ts file
    end
    KFK->>AO: SegmentMessageListener onMessage
    par Save to database
        AO->>DB: Upsert TranscodedSegment row
    and Update live window
        AO->>RDS: Right push segment and trim to last 10 per resolution
    end
```

Redis keys are `stream:<assetId>:segments:<resolution>` and each list is trimmed
to the ten most recent segments, which is what makes the live playlist slide.

### 5. Live moderation and blocking

```mermaid
flowchart TD
    KUPD[Kafka media-moderation-update]
    ML[ModerationUpdateListener]
    ACT{Moderation status}
    SAFE[SafeAction keeps current status]
    REVIEW[ReviewAction keeps current status]
    VIOL[ViolationAction increments Redis counter]
    BLK[MediaService blockMedia sets status BLOCKED and active false]
    LMH[LiveModerationUpdateHandler]
    EVENT[MediaBlockedEvent to media-updates]
    RTCON[rtmp-server block-media consumer rejects session]

    KUPD --> ML --> ACT
    ACT -->|APPROVED| SAFE
    ACT -->|FLAGGED| REVIEW
    ACT -->|REJECTED| VIOL
    VIOL -->|counter above 2| BLK --> LMH --> EVENT
    EVENT --> RTCON
```

### 6. Stop the broadcast and convert to VOD

```mermaid
sequenceDiagram
    participant ENC as Encoder
    participant NMS as rtmp-server
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant DB as PostgreSQL
    participant PLG as PlaylistGeneratorWorker
    participant S3 as S3 transcoded bucket
    participant KFK as Kafka
    participant EVT as Event service

    ENC->>NMS: Stop publishing
    NMS->>NMS: donePublish clears session, mapping and active job
    NMS->>GW: PUT /v1/live/end/mediaId
    GW->>AO: LiveController endLive
    AO->>KFK: live-updates LIVE_ENDED
    AO->>PLG: LiveMediaFinishHandler trigger
    PLG->>DB: Read all live segments for each resolution
    PLG->>S3: Upload variant playlists and master m3u8
    AO->>DB: Asset type becomes VIDEO, cdnURL set, Media status ENDED
    KFK->>EVT: Live ended event
    EVT-->>ENC: Webhook LIVE_ENDED
```

After this step the recording behaves like a normal VOD asset whose master
playlist is the generated one.

## Viewer perspective

### 1. Obtain playback credentials

```mermaid
sequenceDiagram
    participant SDK as Platform or SDK backend
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant DB as PostgreSQL

    SDK->>GW: GET /v1/media/mediaId/generate-tokens with API key headers
    GW->>AO: MediaController generateTokens
    AO->>DB: Save MediaAccessToken with refresh token and validity
    AO-->>SDK: access token for 10 minutes and refresh token
```

The access token embeds the `assetId` and the `userId`. The gateway
`AccessTokenFilter` validates the token and injects `X-ASSET-ID` and
`X-USER-ID` headers for downstream calls.

### 2. Fetch and follow the live playlist

```mermaid
sequenceDiagram
    participant P as Player
    participant GW as API Gateway
    participant AO as asset-onboarding
    participant RDS as Redis
    participant CDN as CloudFront CDN

    P->>GW: GET /v1/watch/mediaId with X-ACCESS-TOKEN
    GW->>GW: Validate JWT and inject X-ASSET-ID and X-USER-ID
    GW->>AO: WatchController watch with start default minus one
    AO->>AO: Check media active and status READY or LIVE
    AO->>AO: Compare X-ASSET-ID with media video asset id
    AO-->>P: Live master playlist with four variants

    loop Every segment duration
        P->>GW: GET /v1/watch/live/mediaId/resolution/playlist.m3u8
        GW->>AO: WatchController watchResolution
        AO->>AO: Check asset type is LIVE_VIDEO
        AO->>RDS: Read latest 10 segments for that resolution
        AO-->>P: Variant playlist with segment URLs
        P->>CDN: GET segment ts files
        CDN-->>P: Segment bytes
    end
```

Details:

- The live master playlist is generated in memory by
  `SegmentService.getLiveMasterPlaylist` and lists four variants at 360p, 480p,
  720p, and 1080p.
- The variant playlist is generated by `SegmentService.getLiveVariantPlaylist`
  from the Redis sliding window, so viewers only see the most recent segments.
- Segment and playlist URLs in the playlist come from the delivery security
  profile. The default profile returns the raw CDN URLs.
- Live playback ends when the streamer stops: the media moves to `ENDED`, and
  `isMediaAvailableToWatch` then rejects new live watch calls while the recorded
  VOD playlist remains available through the normal VOD path.

## Live media status transitions

```mermaid
stateDiagram-v2
    [*] --> CREATED: create media with type LIVE
    CREATED --> LIVE: rtmp-server calls startLive with valid pushKey
    LIVE --> ENDED: rtmp-server calls endLive and playlists are generated
    LIVE --> BLOCKED: moderation rejection crosses violation threshold
    LIVE --> FAILED: transcoding cannot continue
    ENDED --> [*]
    BLOCKED --> [*]
    FAILED --> [*]
```

## Message reference for the live path

| Transport | Name | Producer | Consumer |
| --- | --- | --- | --- |
| RabbitMQ | `live_transcoding_jobs` | rtmp-server registry | live-stream-worker pool |
| Kafka | `asset-transcoding-updates` | live-stream-worker `SegmentEventProducer` | asset-onboarding `KafkaConsumer` |
| Kafka | `asset-updates` | live-stream-worker `SegmentEventProducer` | Event service |
| Kafka | `live-updates` | asset-onboarding `LiveEventProducer` | Event service |
| Kafka | `media-moderation-update` | Moderation worker | asset-onboarding `ModerationUpdateListener` |
| Kafka | `media-updates` | asset-onboarding `MediaUpdateProducer` | Event service |
| Kafka | `block-media` | asset-onboarding `MediaBlockedProducer` | rtmp-server `kafkaClient` |
| HTTP registry | `/register`, `/notify`, `/heartbeat` | live-stream-worker | rtmp-server registry API on 7001 |
| HTTP control | `/v1/live/{mediaId}`, `/v1/live/end/{mediaId}` | rtmp-server | asset-onboarding through the gateway |

## Code map

| Stage | Key classes or files |
| --- | --- |
| RTMP ingest and registry | `rtmp_server/src/index.js`, `kafkaClient.js`, `secrets.js` |
| Start and end live | `LiveController`, `LiveVideoAssetCreation`, `LiveMediaFinishHandler` |
| Worker bootstrap | `live_stream_worker App`, `RegistryService`, `HeartbeatService`, `DefaultStreamManager` |
| Worker job handling | `Consumer`, `JobProcessor`, `VideoTranscoder`, `FFMPEGConfigLive` |
| Live segments | `live_stream_worker HlsDirectoryWatcher`, `SegmentEventFactory`, `SegmentEventProducer` |
| Segment storage and window | `asset_onboarding KafkaConsumer`, `SegmentMessageListener`, `SegmentService`, `LiveSegmentUpdateHandler`, `RedisSegmentKVService` |
| Live moderation | `ModerationUpdateListener`, `LiveModerationUpdateHandler`, `ViolationAction`, `MediaService` |
| Viewer playlists | `WatchController`, `WatchService`, `SegmentService`, `DeliverySecurityConfig` |
| Live notifications | `LiveEventProducer`, Event service live handlers, `NotificationProducer` |

## Implementation notes

Behaviours visible in the current code that matter when reading these diagrams:

- `LiveController.startLive` does not enqueue a moderation job. The
  `moderationEnabled` flag is passed in the RabbitMQ job payload, but
  `JobProcessor` ignores it, so live moderation only runs if a moderation job is
  produced by another path.
- `MediaBlockedProducer.send` is an empty stub, so nothing currently publishes
  to the `block-media` topic that the rtmp-server subscribes to. Live blocking
  therefore relies on `MediaBlockedEvent` on `media-updates`, which the rtmp
  server does not consume.
- `LiveModerationUpdateHandler` only raises `MediaBlockedEvent` when the media
  status is already `BLOCKED`, which is set earlier by `ViolationAction`.
- `JobProcessor.retry` republishes to the hardcoded queue name `your-queue`
  instead of `live_transcoding_jobs`.
- `SegmentEventFactory.generate` returns `null` on failure, and
  `HlsDirectoryWatcher` passes that result straight to
  `SegmentEventProducer.sendEvent`, which dereferences the asset id.
- Live segments are effectively unencrypted: `FFMPEGConfigLive` builds the HLS
  command without `hls_key_info_file` even though a key file is written by
  `VideoTranscoder`.
- `SegmentService.getLiveMasterPlaylist` uses a hardcoded
  `http://localhost:8001/...` base for variant playlist URLs.
- `LiveToVODWorker.convert` is an empty stub. The actual live-to-VOD conversion
  happens inline in `LiveMediaFinishHandler` through `PlaylistGeneratorWorker`.
- The `LIVE_CONVERTED` handler exists in the Event service, but the
  `LiveConvertedEvent` production is commented out in `LiveController.endLive`.
- On max retries the live worker simply acknowledges and drops the job without
  emitting a `TRANSCODING_FAILED` style event, so the `FAILED` status is not set
  by the worker.
