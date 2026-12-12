# VOD Streaming Architecture

Current VOD path, based on the service wiring in `docker-compose.yml` and the
implementation walkthrough in [`vod-flow.md`](vod-flow.md). Live/RTMP traffic
is intentionally excluded.

```mermaid
flowchart LR
    Client["Platform / SDK backend"] -->|HTTPS API| Gateway["API Gateway :8001"]
    Player["End-user player"] -->|watch / token / key requests| Gateway

    subgraph Platform["Application services"]
        Gateway --> Asset["asset-onboarding"]
        Asset -->|media, asset, segments| AssetsDB[("PostgreSQL<br/>vsnt_assets")]
        Asset -->|presigned multipart URLs| Client
        Asset -->|transcoding_jobs| Rabbit[("RabbitMQ")]
        Asset -->|moderation_jobs| Rabbit
        Asset -->|media-updates| Kafka[("Kafka")]
        Asset <-->|moderation and transcoding events| Kafka
        Asset -->|build variant and master playlists| S3Out[("S3 transcoded bucket")]
        Asset -->|watch response / delivery cookies| Player

        Rabbit -->|transcoding_jobs| VOD["VOD transcoding worker<br/>FFmpeg / HLS"]
        Rabbit -->|moderation_jobs| Mod["Moderation worker"]
        VOD -->|progress, finish, failure| Kafka
        VOD -->|transcription-jobs| Rabbit
        Rabbit -->|transcription-jobs| Transcriber["Transcription worker<br/>Whisper"]
        Transcriber -->|transcript-event / transcription-completed| Kafka
        Kafka -->|events and webhooks| Events["Event service"]
        Events --> Client
        Kafka --> AI["AI service"]
        AI --> VectorDB[("pgvector")]
    end

    subgraph Storage["Object storage and delivery"]
        S3Raw[("S3 raw bucket")]
        S3Out
        CDN["CloudFront CDN"]
        Secure[("Secure S3 objects<br/>AES-128 keys")]
    end

    Client -->|direct multipart PUT| S3Raw
    VOD -->|download source| S3Raw
    VOD -->|encrypted HLS segments + audio chunks| S3Out
    Transcriber -->|transcript chunks + captions| S3Out
    S3Out --> CDN
    Player -->|master / variant playlists, subtitles, segments| CDN
    Gateway --> KeyServer["asset-onboarding KeyServer"]
    KeyServer -->|fetch key| Secure
    KeyServer -->|AES-128 key bytes| Player
```

## Main flow

1. The SDK creates media and initiates a video upload through the API Gateway.
   Video parts upload directly to the raw S3 bucket; finalization records the
   asset and queues processing.
2. `asset-onboarding` sends the job to RabbitMQ. Moderation is a separate
   RabbitMQ branch; when approved (or when moderation is not required), the VOD
   worker downloads the source, creates encrypted HLS variants and audio chunks,
   then writes output to the transcoded bucket.
3. Kafka progress messages let `asset-onboarding` persist segment metadata.
   On completion, it generates variant and master playlists and marks the media
   ready. Audio chunks are transcribed asynchronously; captions are added after
   the media is ready.
4. For playback, the player gets delivery details from the API, fetches HLS
   playlists and encrypted segments through CloudFront, and requests the AES-128
   key through the KeyServer.

RabbitMQ carries work queues (`transcoding_jobs`, `moderation_jobs`, and
`transcription-jobs`); Kafka carries lifecycle, segment, moderation, transcript,
and notification events. Moderation is included because `moderation-worker` is
enabled in the current root Compose configuration.

For endpoint sequences, message names, and implementation caveats, see
[`vod-flow.md`](vod-flow.md).
