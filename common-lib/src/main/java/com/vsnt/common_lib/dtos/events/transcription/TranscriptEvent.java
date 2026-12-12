package com.vsnt.common_lib.dtos.events.transcription;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TranscriptEvent(
        @JsonProperty("asset_id")
        String assetId,

        @JsonProperty("media_id")
        String mediaId,

        @JsonProperty("org_id")
        String orgId,

        @JsonProperty("chunk_number")
        Integer chunkNumber,

        @JsonProperty("start_time")
        Double startTime,

        @JsonProperty("end_time")
        Double endTime,

        @JsonProperty("transcript")
        String transcript,

        @JsonProperty("language")
        String language
) {}
