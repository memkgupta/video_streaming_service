package com.vsnt.common_lib.dtos.events.transcription;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Published by the transcriber once the caption bundle has been written to S3.
 *
 * <p>The event carries S3 keys rather than CDN URLs. asset-onboarding builds the
 * public URL from its own CDN configuration so an untrusted producer cannot
 * inject an arbitrary URL.</p>
 */
public record TranscriptionCompletedEvent(
        @JsonProperty("asset_id")
        String assetId,

        @JsonProperty("media_id")
        String mediaId,

        @JsonProperty("srt_key")
        String srtKey,

        @JsonProperty("vtt_key")
        String vttKey,

        @JsonProperty("playlist_key")
        String playlistKey,

        @JsonProperty("language")
        String language,

        @JsonProperty("duration")
        Double duration
) {}
