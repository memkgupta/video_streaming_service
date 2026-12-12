package com.vsnt.admin_api.dashboard;

import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Repository
public class PlaybackTelemetryRepository {
    private static final long MAX_HEARTBEAT_SECONDS = 30;
    private static final Set<String> EVENT_TYPES = Set.of("START", "PROGRESS", "PAUSE", "END");
    private static final Set<String> DEVICE_CLASSES = Set.of("mobile", "desktop", "tv", "tablet", "other");

    private final JdbcTemplate jdbc;

    public PlaybackTelemetryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Resolves the tenant and media solely from the asset ID in the verified delivery token. */
    public MediaOwner resolveMediaOwner(String assetId) {
        try {
            return jdbc.queryForObject("""
                    SELECT id::text AS media_id, org_id::text AS org_id
                      FROM media
                     WHERE video_asset = CAST(? AS bigint) AND active = TRUE
                    """, (rs, rowNum) -> new MediaOwner(UUID.fromString(rs.getString("media_id")),
                    rs.getString("org_id")), assetId);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw new UnknownPlaybackAssetException();
        }
    }

    @Transactional
    public IngestResult ingest(MediaOwner owner, PlaybackTelemetryRequest event) {
        if (event == null) throw new InvalidPlaybackEventException("Invalid playback event");
        String type = normalizeEventType(event.eventType());
        validate(event, type);

        if (existsEvent(event.eventId())) return IngestResult.DUPLICATE;
        if ("START".equals(type)) return start(owner, event);

        SessionState previous = lockSession(event.sessionId(), owner);
        if (previous == null || previous.ended() || event.sequence() <= previous.sequence()
                || !event.occurredAt().isAfter(previous.occurredAt())) return IngestResult.IGNORED;

        long watchSeconds = validatedWatchSeconds(previous, event);
        int inserted = jdbc.update("""
                INSERT INTO dashboard_playback_event
                    (event_id, session_id, org_id, occurred_at, sequence, event_type, watch_seconds, rendition, throughput_bps)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, event.eventId(), event.sessionId(), owner.organizationId(), Timestamp.from(event.occurredAt()),
                event.sequence(), type, watchSeconds, safeLabel(event.rendition(), 32), event.throughputBps());
        if (inserted == 0) return IngestResult.DUPLICATE;

        jdbc.update("""
                UPDATE dashboard_playback_session
                   SET last_sequence = ?, last_event_at = ?, last_position_seconds = ?, is_playing = ?,
                       ended_at = CASE WHEN ? = 'END' THEN ? ELSE ended_at END
                 WHERE session_id = ? AND org_id = ?
                """, event.sequence(), Timestamp.from(event.occurredAt()), event.positionSeconds(),
                event.playing() && !Set.of("PAUSE", "END").contains(type),
                type, Timestamp.from(event.occurredAt()), event.sessionId(), owner.organizationId());
        return IngestResult.ACCEPTED;
    }

    /** Validates client input before it is acknowledged to the Kafka queue. */
    public void validateForQueue(PlaybackTelemetryRequest event) {
        if (event == null) throw new InvalidPlaybackEventException("Invalid playback event");
        String type = normalizeEventType(event.eventType());
        validate(event, type);
        Instant now = Instant.now();
        if (event.occurredAt().isAfter(now.plus(Duration.ofMinutes(5)))
                || event.occurredAt().isBefore(now.minus(Duration.ofHours(24)))) {
            throw new InvalidPlaybackEventException("Event time is outside the accepted window");
        }
    }

    private IngestResult start(MediaOwner owner, PlaybackTelemetryRequest event) {
        int inserted = jdbc.update("""
                INSERT INTO dashboard_playback_session
                    (session_id, org_id, media_id, started_at, last_sequence, last_event_at,
                     last_position_seconds, is_playing, device_class)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, event.sessionId(), owner.organizationId(), owner.mediaId(), Timestamp.from(event.occurredAt()),
                event.sequence(), Timestamp.from(event.occurredAt()), event.positionSeconds(), event.playing(),
                normalizeDevice(event.deviceClass()));
        if (inserted == 0) return IngestResult.DUPLICATE;
        int eventInserted = jdbc.update("""
                INSERT INTO dashboard_playback_event
                    (event_id, session_id, org_id, occurred_at, sequence, event_type, rendition, throughput_bps)
                VALUES (?, ?, ?, ?, ?, 'START', ?, ?) ON CONFLICT DO NOTHING
                """, event.eventId(), event.sessionId(), owner.organizationId(), Timestamp.from(event.occurredAt()),
                event.sequence(), safeLabel(event.rendition(), 32), event.throughputBps());
        if (eventInserted == 0) throw new DuplicateStartEventException();
        return IngestResult.ACCEPTED;
    }

    private SessionState lockSession(UUID sessionId, MediaOwner owner) {
        return jdbc.query("""
                SELECT last_sequence, last_event_at, last_position_seconds, is_playing, ended_at
                  FROM dashboard_playback_session
                 WHERE session_id = ? AND org_id = ? AND media_id = ? FOR UPDATE
                """, rs -> rs.next() ? new SessionState(rs.getLong("last_sequence"),
                        rs.getTimestamp("last_event_at").toInstant(), rs.getDouble("last_position_seconds"),
                        rs.getBoolean("is_playing"), rs.getTimestamp("ended_at") != null)
                        : null, sessionId, owner.organizationId(), owner.mediaId());
    }

    private boolean existsEvent(UUID eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM dashboard_playback_event WHERE event_id = ?)",
                Boolean.class, eventId));
    }

    static long validatedWatchSeconds(SessionState previous, PlaybackTelemetryRequest event) {
        if (!previous.playing()) return 0;
        long elapsed = Duration.between(previous.occurredAt(), event.occurredAt()).getSeconds();
        double positionDelta = event.positionSeconds() - previous.positionSeconds();
        if (elapsed <= 0 || elapsed > MAX_HEARTBEAT_SECONDS || positionDelta <= 0
                || positionDelta > elapsed * 2.0 + 1) return 0;
        return Math.min(elapsed, MAX_HEARTBEAT_SECONDS);
    }

    private static void validate(PlaybackTelemetryRequest event, String type) {
        if (event == null || event.eventId() == null || event.sessionId() == null || event.occurredAt() == null
                || !EVENT_TYPES.contains(type) || event.sequence() < 0 || !Double.isFinite(event.positionSeconds())
                || event.positionSeconds() < 0 || event.positionSeconds() > 10_000_000
                || ("START".equals(type) && !event.playing())
                || (event.throughputBps() != null && (event.throughputBps() < 0 || event.throughputBps() > 10_000_000_000L))) {
            throw new InvalidPlaybackEventException("Invalid playback event");
        }
    }

    private static String normalizeEventType(String type) {
        return type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeDevice(String device) {
        String normalized = device == null ? "other" : device.trim().toLowerCase(Locale.ROOT);
        return DEVICE_CLASSES.contains(normalized) ? normalized : "other";
    }

    private static String safeLabel(String value, int maxLength) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > maxLength || !normalized.matches("[A-Za-z0-9._-]+")) return null;
        return normalized;
    }

    public record MediaOwner(UUID mediaId, String organizationId) { }
    record SessionState(long sequence, Instant occurredAt, double positionSeconds, boolean playing, boolean ended) { }
    public enum IngestResult { ACCEPTED, DUPLICATE, IGNORED }
    public static final class UnknownPlaybackAssetException extends RuntimeException { }
    public static final class DuplicateStartEventException extends RuntimeException { }
    public static final class InvalidPlaybackEventException extends RuntimeException {
        public InvalidPlaybackEventException(String message) { super(message); }
    }
}
