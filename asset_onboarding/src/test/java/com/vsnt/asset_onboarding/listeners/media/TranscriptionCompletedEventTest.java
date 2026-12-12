package com.vsnt.asset_onboarding.listeners.media;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.common_lib.dtos.events.transcription.TranscriptionCompletedEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TranscriptionCompletedEventTest {

    @Test
    void deserialisesSnakeCasePayloadFromTheTranscriber() throws Exception {
        String json = """
                {
                  "asset_id": "42",
                  "media_id": "9f2b1c1e-2a3d-4f5a-8b7c-6d5e4f3a2b1c",
                  "srt_key": "transcoded/42/subtitles/en/captions.srt",
                  "vtt_key": "transcoded/42/subtitles/en/captions.vtt",
                  "playlist_key": "transcoded/42/subtitles/en/captions.m3u8",
                  "language": "en",
                  "duration": 12.5
                }
                """;

        TranscriptionCompletedEvent event =
                new ObjectMapper().readValue(json, TranscriptionCompletedEvent.class);

        assertEquals("42", event.assetId());
        assertEquals("9f2b1c1e-2a3d-4f5a-8b7c-6d5e4f3a2b1c", event.mediaId());
        assertEquals("transcoded/42/subtitles/en/captions.srt", event.srtKey());
        assertEquals("transcoded/42/subtitles/en/captions.m3u8", event.playlistKey());
        assertEquals("en", event.language());
        assertEquals(12.5, event.duration());
    }
}
