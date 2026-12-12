# sdk-js-server

The SDK provides `StreamOpsClient` for the media API and playback telemetry endpoint.

## Playback telemetry

Send player observations using the short-lived `access_token` returned by
`generateTokens`. The token is sent in the `X-ACCESS-TOKEN` header. Organization
and media IDs are intentionally not accepted in telemetry events; the API
resolves both from the verified delivery token.

```ts
import { randomUUID } from "node:crypto"
import { StreamOpsClient, PlaybackTelemetryEvent } from "sdk-js-server"

const client = new StreamOpsClient(apiKey, apiSecret, {
  // Optional: override the gateway endpoint for non-default deployments.
  playbackTelemetryEndpoint: "https://api.example.com/api/admin/v1/telemetry/playback",
})

const { access_token: deliveryToken } = await client.generateTokens(mediaId, userId)

const event: PlaybackTelemetryEvent = {
  eventId: randomUUID(),
  sessionId: randomUUID(),
  sequence: 0,
  eventType: "START",
  occurredAt: new Date().toISOString(),
  positionSeconds: 0,
  playing: true,
  deviceClass: "desktop",
}

await client.recordPlaybackTelemetry(deliveryToken, event)
```

Call `recordPlaybackTelemetry` for each `START`, `PROGRESS`, `PAUSE`, or `END`
observation. The SDK sends a single event per request; applications should send
progress observations periodically (the server accepts intervals up to 30
seconds) and on pause/end. Keep `sequence` increasing within a session and use
unique event IDs. Device class, rendition, and throughput are player-observed
values, not CDN measurements. The endpoint defaults to
`http://localhost:8001/api/admin/v1/telemetry/playback` and can be overridden
with `playbackTelemetryEndpoint`.
