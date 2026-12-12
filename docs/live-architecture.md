# Live Streaming Architecture (Current)

This diagram summarizes the live path implemented by `rtmp_server`,
`live_stream_worker`, and `asset_onboarding`. Solid arrows are active data or
control paths; dashed arrows denote lifecycle/notification paths. This is an
implementation view, not a target-state design.

```mermaid
flowchart LR
    Publisher["Broadcaster / encoder"]
    Player["Player"]

    subgraph Control["Control plane"]
        Gateway["API Gateway :8001"]
        Assets["asset-onboarding :8081<br/>LiveController · WatchController"]
        DB[("PostgreSQL<br/>Media, Asset, segments")]
    end

    subgraph Ingest["Ingest and transcode"]
        RTMP["rtmp-server<br/>NodeMediaServer :1935<br/>Registry API :7001"]
        Queue[("RabbitMQ<br/>live_transcoding_jobs")]
        Workers["live-stream-worker pool<br/>FFmpeg → HLS variants"]
    end

    subgraph LiveState["Live segment state"]
        S3[("S3 transcoded bucket<br/>live .ts segments")]
        Kafka[("Kafka")]
        Redis[("Redis<br/>sliding window: last 10 segments<br/>per asset / resolution")]
    end

    CDN["CloudFront CDN"]
    Events["Event service / webhooks"]

    Publisher -->|"RTMP publish + pushKey"| RTMP
    RTMP -->|"start/end live HTTP"| Gateway
    Gateway --> Assets
    Assets -->|"validate pushKey; create/update live asset"| DB
    Assets -.->|"LIVE_STARTED / LIVE_ENDED"| Kafka
    Kafka -.-> Events

    RTMP -->|"enqueue mediaId, assetId, encryptionKey"| Queue
    Queue --> Workers
    Workers -->|"upload HLS segments"| S3
    Workers -->|"segment update events"| Kafka
    Kafka -->|"asset-transcoding-updates"| Assets
    Assets -->|"persist segment metadata"| DB
    Assets -->|"append + trim live window"| Redis

    Player -->|"token and watch/playlist requests"| Gateway
    Gateway --> Assets
    Assets -->|"live master playlist"| Player
    Assets -->|"variant playlist from Redis window"| Player
    Player -->|"fetch segment URLs"| CDN
    CDN --> S3

    Workers <-->|"register / notify / heartbeat"| RTMP
    RTMP -.->|"republish job after worker timeout"| Queue
```

## Reading the flow

- The publisher first creates a `LIVE` media record and receives a push key.
  On RTMP publish, the RTMP server asks the API to start the live session;
  asset onboarding validates the key, creates the live asset, and returns the
  job details used to enqueue transcoding.
- Workers pull the RTMP stream and produce adaptive HLS segments. Segment
  updates travel through Kafka to asset onboarding, which stores metadata in
  PostgreSQL and maintains the Redis sliding window used for live playlists.
- Playlist requests go through the API. Segment bytes are delivered from S3
  through CloudFront. When a broadcast ends, asset onboarding generates VOD
  playlists from stored segments.
- The worker registry handles assignment and heartbeat-based recovery. If a
  worker is considered dead, the RTMP server republishes its job.

## Current implementation caveats

- Live moderation/blocking is not reliably wired end-to-end: the media-block
  producer is a stub, and the RTMP server does not consume the media-updates
  event used by the moderation handler.
- The worker retry path republishes to a hardcoded queue (`your-queue`), rather
  than `live_transcoding_jobs`.
- The live FFmpeg HLS command does not apply the encryption key, despite the
  worker writing key material.
- The default master playlist builder includes a hardcoded localhost URL.
- Live-to-VOD conversion is performed inline by `LiveMediaFinishHandler` and
  `PlaylistGeneratorWorker`; `LiveToVODWorker` is currently a stub.

For request-by-request sequences and the service/message code map, see
[`live-flow.md`](live-flow.md).
