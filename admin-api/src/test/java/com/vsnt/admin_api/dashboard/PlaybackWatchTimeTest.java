package com.vsnt.admin_api.dashboard;

import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlaybackWatchTimeTest {
    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void countsOnlyPlausiblePlayingIntervalsAndCapsHeartbeatGaps() {
        assertEquals(15, watchDelta(true, 15, 15));
        assertEquals(0, watchDelta(false, 15, 15));
        assertEquals(0, watchDelta(true, 15, 0)); // stalled playback
        assertEquals(0, watchDelta(true, 15, -2)); // seek backwards
        assertEquals(0, watchDelta(true, 40, 40)); // dropped-heartbeat gap
        assertEquals(0, watchDelta(true, 10, 40)); // implausible forward seek
    }

    private static long watchDelta(boolean previouslyPlaying, long elapsed, double positionDelta) {
        PlaybackTelemetryRepository.SessionState previous = new PlaybackTelemetryRepository.SessionState(
                1, BASE, 20, previouslyPlaying, false);
        PlaybackTelemetryRequest next = new PlaybackTelemetryRequest(UUID.randomUUID(), UUID.randomUUID(),
                2, "PROGRESS", BASE.plusSeconds(elapsed), 20 + positionDelta, true,
                "desktop", null, null);
        return PlaybackTelemetryRepository.validatedWatchSeconds(previous, next);
    }
}
