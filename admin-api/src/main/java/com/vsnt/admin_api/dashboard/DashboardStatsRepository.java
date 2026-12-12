package com.vsnt.admin_api.dashboard;

import com.vsnt.admin_api.dtos.DashboardQuickStats;
import com.vsnt.admin_api.dtos.DashboardQuickStats.DimensionCount;
import com.vsnt.admin_api.dtos.DashboardQuickStats.ReportingPeriod;
import com.vsnt.admin_api.dtos.DashboardQuickStats.TrafficBreakdownToday;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class DashboardStatsRepository {
    private static final String STATUS_ROWS_SQL = """
            SELECT id::text AS media_id, status::text AS media_status, block_reason::text AS block_reason
              FROM media
             WHERE org_id = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public DashboardStatsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public DatabaseSnapshot calculate(String organizationId, ZoneId zoneId) {
        LocalDate today = LocalDate.now(zoneId);
        Instant start = today.atStartOfDay(zoneId).toInstant();
        Instant end = today.plusDays(1).atStartOfDay(zoneId).toInstant();

        Aggregate aggregate = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) AS total_assets,
                       COUNT(*) FILTER (WHERE m.status::text IN ('1', 'PROCESSING')) AS processing_assets,
                       COUNT(*) FILTER (WHERE m.status::text IN ('2', 'READY')) AS ready_assets,
                       COUNT(*) FILTER (WHERE m.status::text IN ('6', 'BLOCKED')
                           AND m.block_reason::text = 'MODERATION') AS moderation_failed_assets,
                       COUNT(*) FILTER (WHERE created_at >= ? AND created_at < ?) AS uploaded_today,
                       COALESCE(SUM(a.file_size), 0) AS storage_used_bytes,
                       AVG(EXTRACT(EPOCH FROM (m.processing_completed_at - m.processing_started_at)))
                           FILTER (WHERE m.status::text IN ('2', 'READY')
                               AND m.processing_started_at IS NOT NULL
                               AND m.processing_completed_at >= m.processing_started_at)
                           AS average_processing_seconds
                  FROM media m
                  LEFT JOIN asset a ON a.id = m.video_asset
                 WHERE m.org_id = ?
                """, (rs, rowNum) -> {
                    Object average = rs.getObject("average_processing_seconds");
                    return new Aggregate(rs.getLong("total_assets"), rs.getLong("processing_assets"),
                            rs.getLong("ready_assets"), rs.getLong("moderation_failed_assets"),
                            rs.getLong("uploaded_today"), rs.getLong("storage_used_bytes"),
                            average == null ? null : ((Number) average).doubleValue());
                }, Timestamp.from(start), Timestamp.from(end), organizationId);
        DashboardQuickStats stats = new DashboardQuickStats(aggregate.totalAssets(),
                aggregate.processingAssets(), aggregate.readyToStreamAssets(),
                aggregate.moderationFailedAssets(), aggregate.assetsUploadedToday(),
                uploadFrequency(organizationId, start, end), aggregate.storageUsedBytes(),
                aggregate.averageProcessingTimeSeconds(),
                playbackCount(organizationId, start, end), playbackCount(organizationId, null, null),
                watchSeconds(organizationId, start, end), watchSeconds(organizationId, null, null),
                null, null, trafficBreakdown(organizationId, start, end), null, null,
                new ReportingPeriod(start, end, zoneId.getId()));

        Map<String, String> statuses = new HashMap<>();
        jdbcTemplate.query(STATUS_ROWS_SQL, (RowCallbackHandler) rs -> statuses.put(rs.getString("media_id"),
                normalizeStatus(rs.getString("media_status"), rs.getString("block_reason"))), organizationId);
        return new DatabaseSnapshot(stats, statuses);
    }

    private long playbackCount(String organizationId, Instant start, Instant end) {
        if (start == null) {
            Long total = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM dashboard_playback_session WHERE org_id = ?
                    """, Long.class, organizationId);
            return total == null ? 0 : total;
        }
        Long today = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM dashboard_playback_session
                 WHERE org_id = ? AND started_at >= ? AND started_at < ?
                """, Long.class, organizationId, Timestamp.from(start), Timestamp.from(end));
        return today == null ? 0 : today;
    }

    private long watchSeconds(String organizationId, Instant start, Instant end) {
        Long seconds;
        if (start == null) {
            seconds = jdbcTemplate.queryForObject("""
                    SELECT COALESCE(SUM(watch_seconds), 0)
                      FROM dashboard_playback_event WHERE org_id = ?
                    """, Long.class, organizationId);
        } else {
            seconds = jdbcTemplate.queryForObject("""
                    SELECT COALESCE(SUM(watch_seconds), 0)
                      FROM dashboard_playback_event
                     WHERE org_id = ? AND occurred_at >= ? AND occurred_at < ?
                    """, Long.class, organizationId, Timestamp.from(start), Timestamp.from(end));
        }
        return seconds == null ? 0 : seconds;
    }

    private TrafficBreakdownToday trafficBreakdown(String organizationId, Instant start, Instant end) {
        List<DimensionCount> devices = dimensionCounts("""
                SELECT device_class AS dimension, COUNT(*) AS sessions
                  FROM dashboard_playback_session
                 WHERE org_id = ? AND started_at >= ? AND started_at < ?
                 GROUP BY device_class ORDER BY sessions DESC
                """, organizationId, start, end);
        List<DimensionCount> qualities = dimensionCounts("""
                SELECT rendition AS dimension, COUNT(DISTINCT session_id) AS sessions
                  FROM dashboard_playback_event
                 WHERE org_id = ? AND occurred_at >= ? AND occurred_at < ? AND rendition IS NOT NULL
                 GROUP BY rendition ORDER BY sessions DESC
                """, organizationId, start, end);
        List<DimensionCount> bandwidth = jdbcTemplate.query("""
                SELECT CASE
                         WHEN throughput_bps < 1000000 THEN '<1 Mbps'
                         WHEN throughput_bps < 3000000 THEN '1-3 Mbps'
                         WHEN throughput_bps < 8000000 THEN '3-8 Mbps'
                         ELSE '>=8 Mbps'
                       END AS dimension,
                       COUNT(DISTINCT session_id) AS sessions
                  FROM dashboard_playback_event
                 WHERE org_id = ? AND occurred_at >= ? AND occurred_at < ? AND throughput_bps IS NOT NULL
                 GROUP BY dimension ORDER BY dimension
                """, (rs, rowNum) -> new DimensionCount(rs.getString("dimension"), rs.getLong("sessions")),
                organizationId, Timestamp.from(start), Timestamp.from(end));
        return new TrafficBreakdownToday(List.of(), devices, bandwidth, qualities,
                "unavailable", "player-observed", "throughput-bps-v1");
    }

    private List<DimensionCount> dimensionCounts(String sql, String organizationId, Instant start, Instant end) {
        return jdbcTemplate.query(sql,
                (rs, rowNum) -> new DimensionCount(rs.getString("dimension"), rs.getLong("sessions")),
                organizationId, Timestamp.from(start), Timestamp.from(end));
    }

    private List<DashboardQuickStats.UploadFrequency> uploadFrequency(
            String organizationId, Instant start, Instant end) {
        Map<Integer, Long> hourlyCounts = new HashMap<>();
        jdbcTemplate.query("""
                SELECT EXTRACT(HOUR FROM created_at)::int AS upload_hour, COUNT(*) AS upload_count
                  FROM media
                 WHERE org_id = ? AND created_at >= ? AND created_at < ?
                 GROUP BY upload_hour
                """, (RowCallbackHandler) rs -> hourlyCounts.put(rs.getInt("upload_hour"), rs.getLong("upload_count")),
                organizationId, Timestamp.from(start), Timestamp.from(end));

        List<DashboardQuickStats.UploadFrequency> result = new ArrayList<>(24);
        for (int hour = 0; hour < 24; hour++) {
            result.add(new DashboardQuickStats.UploadFrequency(String.format("%02d:00", hour),
                    hourlyCounts.getOrDefault(hour, 0L)));
        }
        return result;
    }

    private static String normalizeStatus(String value, String blockReason) {
        if (value == null) return "UNKNOWN";
        String normalized = switch (value.toUpperCase()) {
            case "1" -> "PROCESSING";
            case "2" -> "READY";
            case "6" -> "BLOCKED";
            default -> value.toUpperCase();
        };
        return "BLOCKED".equals(normalized) && blockReason != null
                ? "BLOCKED:" + blockReason.toUpperCase() : normalized;
    }

    public record DatabaseSnapshot(DashboardQuickStats stats, Map<String, String> mediaStatuses) { }

    private record Aggregate(long totalAssets, long processingAssets, long readyToStreamAssets,
                             long moderationFailedAssets, long assetsUploadedToday,
                             long storageUsedBytes, Double averageProcessingTimeSeconds) { }
}
