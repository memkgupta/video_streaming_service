import { SdkError } from "../errors/error.js"
import { PlaybackTelemetryEvent, PlaybackTelemetryResponse } from "../types/types.js"

export class PlaybackTelemetryClient {
  private readonly endpoint: string
  private readonly timeout: number

  constructor(endpoint: string, timeout = 5_000) {
    this.endpoint = endpoint
    this.timeout = timeout
  }

  async record(
    deliveryToken: string,
    event: PlaybackTelemetryEvent
  ): Promise<PlaybackTelemetryResponse> {
    if (!deliveryToken?.trim()) {
      throw new TypeError("A playback delivery token is required")
    }

    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), this.timeout)

    try {
      const response = await fetch(this.endpoint, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "Cache-Control": "no-store",
          "X-ACCESS-TOKEN": deliveryToken,
        },
        body: JSON.stringify(event),
        signal: controller.signal,
      })

      const bodyText = await response.text()
      let body: unknown = bodyText
      if (bodyText) {
        try {
          body = JSON.parse(bodyText)
        } catch {
          // Preserve a non-JSON error body for SdkError consumers.
        }
      }

      if (!response.ok) {
        throw new SdkError(
          `Playback telemetry request failed: POST ${this.endpoint}`,
          response.status,
          body
        )
      }

      return body as PlaybackTelemetryResponse
    } finally {
      clearTimeout(timer)
    }
  }
}
