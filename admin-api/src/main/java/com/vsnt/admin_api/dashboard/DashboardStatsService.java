package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.DashboardStatsRepository.DatabaseSnapshot;
import com.vsnt.admin_api.dtos.DashboardQuickStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

@Service
public class DashboardStatsService {
    private static final Logger log = LoggerFactory.getLogger(DashboardStatsService.class);
    private static final String CACHE_KEY_PREFIX = "admin:dashboard:quick-stats:";
    private static final String STATUS_HASH_SUFFIX = ":media-statuses";

    private final DashboardStatsRepository repository;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration cacheTtl;
    private final ZoneId timeZone;

    public DashboardStatsService(DashboardStatsRepository repository,
                                 StringRedisTemplate redis,
                                 ObjectMapper objectMapper,
                                 @Value("${app.dashboard.cache-ttl:10m}") Duration cacheTtl,
                                 @Value("${app.dashboard.time-zone:UTC}") String timeZone) {
        if (cacheTtl.isNegative() || cacheTtl.isZero()) {
            throw new IllegalStateException("Dashboard cache TTL must be positive");
        }
        this.repository = repository;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.cacheTtl = cacheTtl;
        this.timeZone = ZoneId.of(timeZone);
    }

    public DashboardQuickStats getQuickStats(String organizationId) {
        String key = cacheKey(organizationId);
        try {
            DashboardQuickStats cached = readStats(key);
            if (cached != null && Boolean.TRUE.equals(redis.hasKey(statusHashKey(key)))) return cached;
        } catch (RuntimeException e) {
            log.warn("Dashboard cache read failed; calculating stats from the asset database");
        }

        DatabaseSnapshot calculated = repository.calculate(organizationId, timeZone);
        try {
            writeSnapshot(key, calculated);
        } catch (RuntimeException e) {
            log.warn("Dashboard cache write failed; returning database-calculated stats");
        }
        return calculated.stats();
    }

    /** Playback changes can affect multiple displayed metrics, so discard the tenant snapshot. */
    public void invalidateTelemetryStats(String organizationId) {
        try {
            invalidate(cacheKey(organizationId));
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring dashboard cache invalidation for invalid organization identifier");
        }
    }

    /** Applies a lifecycle event to a warm tenant cache. Database fallback remains authoritative on a miss. */
    public synchronized void applyStatusUpdate(String organizationId, String mediaId, String newStatus) {
        final String key;
        try {
            key = cacheKey(organizationId);
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring dashboard event with invalid organization identifier");
            return;
        }

        DashboardQuickStats current;
        String previousStatus;
        try {
            current = readStats(key);
            if (current == null) return;
            if ("READY".equals(newStatus)) {
                // The completion timestamp is persisted with READY. Recompute the average from
                // the owner database on the next read instead of serving a stale cached average.
                invalidate(key);
                return;
            }
            HashOperations<String, String, String> statuses = redis.opsForHash();
            previousStatus = statuses.get(statusHashKey(key), mediaId);
            if (previousStatus == null) {
                // A media item was added after the DB snapshot. Refresh all counters so uploads and
                // storage (which cannot be inferred from a lifecycle event) remain accurate.
                invalidate(key);
                return;
            }
            statuses.put(statusHashKey(key), mediaId, newStatus);
        } catch (RuntimeException e) {
            invalidate(key);
            log.warn("Dashboard cache update failed; status event will be reflected by the next database refresh");
            return;
        }

        DashboardQuickStats stats = current;
        if (!previousStatus.equals(newStatus)) {
            stats = withDelta(stats, 0, previousStatus, -1);
            stats = withDelta(stats, 0, newStatus, 1);
        }

        try {
            writeStatsPreservingTtl(key, stats);
        } catch (RuntimeException e) {
            invalidate(key);
            log.warn("Dashboard cache update could not be saved");
        }
    }

    public static String statusForEvent(String eventType) {
        if (eventType == null) return null;
        return switch (eventType) {
            case "MEDIA_PROCESSING", "MEDIA_UNDER_REVIEW" -> "PROCESSING";
            case "MEDIA_PUBLISHED" -> "READY";
            case "MEDIA_BLOCKED" -> "BLOCKED";
            default -> null;
        };
    }

    public static String statusForEvent(String eventType, String blockReason) {
        if (eventType == null) return null;
        return switch (eventType) {
            case "MEDIA_BLOCKED" -> blockReason == null || blockReason.isBlank()
                    ? null : "BLOCKED:" + blockReason.trim().toUpperCase();
            default -> statusForEvent(eventType);
        };
    }

    private DashboardQuickStats readStats(String key) {
        String json = redis.opsForValue().get(key);
        if (json == null) return null;
        try {
            return objectMapper.readValue(json, DashboardQuickStats.class);
        } catch (JsonProcessingException e) {
            redis.delete(key);
            redis.delete(statusHashKey(key));
            return null;
        }
    }

    private void writeSnapshot(String key, DatabaseSnapshot snapshot) {
        String statusKey = statusHashKey(key);
        redis.delete(statusKey);
        Map<String, String> mediaStatuses = new java.util.HashMap<>(snapshot.mediaStatuses());
        mediaStatuses.putIfAbsent("__cache_initialized__", "");
        redis.<String, String>opsForHash().putAll(statusKey, mediaStatuses);
        Duration ttl = effectiveCacheTtl();
        redis.expire(statusKey, ttl);
        writeStats(key, snapshot.stats(), ttl);
    }

    private void writeStats(String key, DashboardQuickStats stats) {
        writeStats(key, stats, effectiveCacheTtl());
    }

    private void writeStatsPreservingTtl(String key, DashboardQuickStats stats) {
        Long remainingMillis = redis.getExpire(key, TimeUnit.MILLISECONDS);
        Duration ttl = remainingMillis == null || remainingMillis <= 0
                ? effectiveCacheTtl() : Duration.ofMillis(remainingMillis);
        writeStats(key, stats, ttl);
    }

    private void writeStats(String key, DashboardQuickStats stats, Duration ttl) {
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(stats), ttl);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize dashboard cache entry", e);
        }
    }

    private Duration effectiveCacheTtl() {
        Instant now = Instant.now();
        Instant nextDay = LocalDate.now(timeZone).plusDays(1).atStartOfDay(timeZone).toInstant();
        Duration untilNextDay = Duration.between(now, nextDay);
        return untilNextDay.compareTo(cacheTtl) < 0 ? untilNextDay : cacheTtl;
    }

    private static String statusHashKey(String statsKey) {
        return statsKey + STATUS_HASH_SUFFIX;
    }

    private void invalidate(String statsKey) {
        try {
            redis.delete(statsKey);
            redis.delete(statusHashKey(statsKey));
        } catch (RuntimeException e) {
            log.warn("Dashboard cache could not be invalidated after an update failure");
        }
    }

    private static DashboardQuickStats withDelta(DashboardQuickStats stats, long totalDelta,
                                                  String status, long delta) {
        long processing = stats.processingAssets();
        long ready = stats.readyToStreamAssets();
        long moderationFailed = stats.moderationFailedAssets();
        switch (status) {
            case "PROCESSING" -> processing = Math.max(0, processing + delta);
            case "READY" -> ready = Math.max(0, ready + delta);
            case "BLOCKED:MODERATION" -> moderationFailed = Math.max(0, moderationFailed + delta);
            default -> { }
        }
        return new DashboardQuickStats(Math.max(0, stats.totalAssets() + totalDelta), processing,
                ready, moderationFailed, stats.assetsUploadedToday(), stats.uploadFrequency(),
                stats.storageUsedBytes(), stats.averageProcessingTimeSeconds(), stats.playbackVolumeToday(),
                stats.playbackVolumeTotal(), stats.watchSecondsToday(), stats.watchSecondsTotal(),
                stats.deliveryBytesToday(), stats.deliveryBytesTotal(), stats.trafficBreakdownToday(),
                stats.aiCreditsToday(), stats.aiCreditsTotal(), stats.reportingPeriod());
    }

    private static String cacheKey(String organizationId) {
        UUID.fromString(organizationId);
        return CACHE_KEY_PREFIX + organizationId;
    }

}
