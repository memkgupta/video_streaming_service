package com.vsnt.admin_api.dtos;

import java.time.Instant;
import java.util.UUID;

/** Playback observations contain no organization or media identifier; both are resolved from the token. */
public record PlaybackTelemetryRequest(
        UUID eventId,
        UUID sessionId,
        long sequence,
        String eventType,
        Instant occurredAt,
        double positionSeconds,
        boolean playing,
        String deviceClass,
        String rendition,
        Long throughputBps
) { }
