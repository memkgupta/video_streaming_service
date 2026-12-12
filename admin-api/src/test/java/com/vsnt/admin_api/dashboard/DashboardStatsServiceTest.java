package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.DashboardStatsRepository.DatabaseSnapshot;
import com.vsnt.admin_api.dtos.DashboardQuickStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.HashOperations;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DashboardStatsServiceTest {
    private final DashboardStatsRepository repository = mock(DashboardStatsRepository.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final HashOperations<String, Object, Object> hashes = mock(HashOperations.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private DashboardStatsService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForHash()).thenReturn(hashes);
        service = new DashboardStatsService(repository, redis, objectMapper, Duration.ofMinutes(10), "UTC");
    }

    @Test
    void cacheMissCalculatesTenantSnapshotFromDatabaseAndCachesIt() {
        String organizationId = UUID.randomUUID().toString();
        DashboardQuickStats stats = new DashboardQuickStats(2, 1, 1, 0, 0, List.of(), 2048, null);
        when(values.get("admin:dashboard:quick-stats:" + organizationId)).thenReturn(null);
        when(repository.calculate(organizationId, ZoneId.of("UTC")))
                .thenReturn(new DatabaseSnapshot(stats, Map.of("media-1", "PROCESSING")));

        DashboardQuickStats result = service.getQuickStats(organizationId);

        assertEquals(stats, result);
        verify(values).set(eq("admin:dashboard:quick-stats:" + organizationId),
                org.mockito.ArgumentMatchers.contains("\"totalAssets\":2"), any(Duration.class));
        verify(hashes).putAll(eq("admin:dashboard:quick-stats:" + organizationId + ":media-statuses"),
                org.mockito.ArgumentMatchers.argThat(statuses -> statuses.containsKey("media-1")));
    }

    @Test
    void lifecycleEventTransitionsCachedCountsIdempotently() throws Exception {
        String organizationId = UUID.randomUUID().toString();
        String mediaId = UUID.randomUUID().toString();
        String key = "admin:dashboard:quick-stats:" + organizationId;
        String warmCache = """
                {"totalAssets":1,"processingAssets":1,"readyToStreamAssets":0,
                "moderationFailedAssets":0,"assetsUploadedToday":0,"uploadFrequency":[],
                "storageUsedBytes":10,"averageProcessingTimeSeconds":null}
                """;
        when(values.get(key)).thenReturn(warmCache);
        when(hashes.get(key + ":media-statuses", mediaId)).thenReturn("PROCESSING");

        service.applyStatusUpdate(organizationId, mediaId, "BLOCKED:MODERATION");

        org.mockito.ArgumentCaptor<String> written = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(values).set(org.mockito.ArgumentMatchers.eq(key), written.capture(), any(Duration.class));
        verify(hashes).put(key + ":media-statuses", mediaId, "BLOCKED:MODERATION");
        JsonNode stats = objectMapper.readTree(written.getValue());
        assertEquals(1, stats.get("totalAssets").asLong());
        assertEquals(0, stats.get("processingAssets").asLong());
        assertEquals(0, stats.get("readyToStreamAssets").asLong());
        assertEquals(1, stats.get("moderationFailedAssets").asLong());
    }

    @Test
    void readyEventInvalidatesCachedAggregateForFreshProcessingDuration() {
        String organizationId = UUID.randomUUID().toString();
        String mediaId = UUID.randomUUID().toString();
        String key = "admin:dashboard:quick-stats:" + organizationId;
        when(values.get(key)).thenReturn("""
                {"totalAssets":1,"processingAssets":1,"readyToStreamAssets":0,
                "moderationFailedAssets":0,"assetsUploadedToday":0,"uploadFrequency":[],
                "storageUsedBytes":10,"averageProcessingTimeSeconds":null}
                """);

        service.applyStatusUpdate(organizationId, mediaId, "READY");

        verify(redis).delete(key);
        verify(redis).delete(key + ":media-statuses");
    }

    @Test
    void knownLifecycleEventsMapToDashboardStatesButViewsAreIgnored() {
        assertEquals("PROCESSING", DashboardStatsService.statusForEvent("MEDIA_PROCESSING"));
        assertEquals("PROCESSING", DashboardStatsService.statusForEvent("MEDIA_UNDER_REVIEW"));
        assertEquals("READY", DashboardStatsService.statusForEvent("MEDIA_PUBLISHED"));
        assertEquals("BLOCKED", DashboardStatsService.statusForEvent("MEDIA_BLOCKED"));
        assertEquals("BLOCKED:MODERATION",
                DashboardStatsService.statusForEvent("MEDIA_BLOCKED", "MODERATION"));
        assertEquals("BLOCKED:MANUAL",
                DashboardStatsService.statusForEvent("MEDIA_BLOCKED", "MANUAL"));
        assertEquals(null, DashboardStatsService.statusForEvent("MEDIA_BLOCKED", null));
        assertEquals(null, DashboardStatsService.statusForEvent("MEDIA_VIEWED"));
    }
}
