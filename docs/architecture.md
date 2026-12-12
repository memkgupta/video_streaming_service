# Application Architecture

This diagram reflects the services and integrations configured in
[`docker-compose.yml`](../docker-compose.yml). It separates synchronous API and
streaming traffic from the asynchronous processing pipeline.

```mermaid
flowchart LR
    Client[Client application / video player]
    Publisher[Live publisher]

    subgraph Platform[Video Streaming Platform]
        Gateway[API Gateway\n:8001]
        Discovery[Service Discovery\nEureka :8761]
        User[User service\n:8080]
        Assets[Asset onboarding service\n:8081]
        Events[Event service]
        AI[AI service]
        RTMP[RTMP server\nRTMP :1935, registry :7001]

        subgraph Workers[Asynchronous workers]
            VOD[VOD transcoding worker\nFFmpeg / HLS]
            Live[Live stream worker\nFFmpeg / HLS]
            Moderation[Moderation worker]
            Transcriber[Transcription worker\nWhisper]
        end

        Rabbit[(RabbitMQ\njob queues)]
        Kafka[(Kafka\nevent topics)]
        Redis[(Redis\nsegment/cache data)]
        Postgres[(PostgreSQL\nusers, assets, notifications)]
        VectorDB[(pgvector\ntranscript embeddings)]
    end

    subgraph AWS[AWS delivery and storage]
        Raw[(S3 raw bucket)]
        Processed[(S3 transcoded bucket\nHLS, keys, transcripts)]
        CDN[CloudFront CDN]
    end

    Client -->|HTTPS API| Gateway
    Gateway --> User
    Gateway --> Assets
    Gateway --> AI
    Gateway --> Discovery
    User -. registers .-> Discovery
    Assets -. registers .-> Discovery
    Events -. registers .-> Discovery
    AI -. registers .-> Discovery

    User --> Postgres
    Assets --> Postgres
    Events --> Postgres
    Assets <--> Redis
    Assets -->|presigned upload URLs| Client
    Client -->|upload video parts| Raw

    Publisher -->|RTMP push| RTMP
    RTMP -->|live start/end API| Gateway
    RTMP -->|live_transcoding_jobs| Rabbit

    Assets -->|transcoding_jobs / moderation_jobs| Rabbit
    Rabbit --> VOD
    Rabbit --> Live
    Rabbit --> Moderation
    VOD -->|transcription-jobs| Rabbit
    Rabbit --> Transcriber

    VOD <--> Raw
    Live --> Processed
    VOD --> Processed
    Transcriber --> Processed
    Moderation -->|moderation result| Kafka
    VOD -->|transcoding progress, finish, fail| Kafka
    Live -->|segment updates and lifecycle events| Kafka
    Transcriber -->|transcript-event| Kafka

    Kafka --> Assets
    Kafka --> Events
    Kafka --> AI
    Kafka -->|block-media| RTMP
    AI --> VectorDB

    Processed --> CDN
    CDN -->|HLS media delivery| Client
    Events -->|webhook notifications| Client
```

## Main processing paths

The detailed VOD walkthrough with upload, moderation, transcoding, playlist
generation, transcription, and playback sequences lives in
[`vod-flow.md`](vod-flow.md). The live streaming walkthrough from both the
streamer and viewer perspectives lives in [`live-flow.md`](live-flow.md).

### Video on demand

```mermaid
sequenceDiagram
    participant C as Client
    participant A as Asset onboarding
    participant S as Raw S3
    participant R as RabbitMQ
    participant V as VOD worker
    participant K as Kafka
    participant T as Transcriber
    participant E as Event service
    participant CDN as CloudFront

    C->>A: Create media / request upload URLs
    C->>S: Upload video parts directly
    C->>A: Finalize upload
    A->>R: Publish transcoding job
    opt Moderation enabled
        A->>R: Publish moderation job
    end
    R->>V: Consume transcoding job
    V->>S: Read raw video and write HLS output and keys
    V->>K: Publish progress / completion / failure events
    V->>R: Publish per-audio-chunk transcription jobs
    R->>T: Consume transcription job
    T->>K: Publish transcript-event
    K->>E: Consume media, asset, and live events
    E-->>C: Deliver configured webhook notification
    C->>CDN: Request playable HLS content
```

### Live streaming

1. A publisher pushes RTMP to the RTMP server.
2. The RTMP server validates the stream through the asset API and publishes a
   `live_transcoding_jobs` message.
3. The live worker produces HLS segments in the transcoded bucket and emits
   Kafka updates. Asset onboarding records available live segments in Redis.
4. The player obtains the live playlist through the API and downloads media
   through CloudFront. A `block-media` Kafka event causes the RTMP server to
   terminate a matching live session.

## Messaging reference

| Transport | Messages used by the current implementation |
| --- | --- |
| RabbitMQ | `transcoding_jobs`, `live_transcoding_jobs`, `moderation_jobs`, `transcription-jobs` |
| Kafka | `media-updates`, `asset-updates`, `live-updates`, `asset-transcoding-updates`, `asset-transcoding-finish`, `asset-transcoding-fail`, `media-moderation-update`, `transcript-event`, `block-media` |

> The moderation-worker service is present in the source tree but commented out
> in the root Compose file. Enable that service to activate its production path.
