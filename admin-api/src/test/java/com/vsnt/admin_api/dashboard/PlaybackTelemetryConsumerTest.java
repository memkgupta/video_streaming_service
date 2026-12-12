package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.IngestResult;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.MediaOwner;
import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlaybackTelemetryConsumerTest {
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final PlaybackTelemetryRepository repository = mock(PlaybackTelemetryRepository.class);
    private final DashboardStatsService statsService = mock(DashboardStatsService.class);
    private final PlaybackTelemetryConsumer consumer =
            new PlaybackTelemetryConsumer(objectMapper, repository, statsService);

    @Test
    void persistsQueuedEventAndInvalidatesTenantCacheAfterAcceptedWrite() throws Exception {
        MediaOwner owner = new MediaOwner(UUID.randomUUID(), UUID.randomUUID().toString());
        PlaybackTelemetryRequest event = new PlaybackTelemetryRequest(UUID.randomUUID(), UUID.randomUUID(),
                0, "START", Instant.now(), 0, true, "desktop", "1080p", 2_000_000L);
        String payload = objectMapper.writeValueAsString(
                new PlaybackTelemetryMessage(owner.mediaId(), owner.organizationId(), event));
        when(repository.ingest(owner, event)).thenReturn(IngestResult.ACCEPTED);

        consumer.consume(payload);

        verify(repository).ingest(owner, event);
        verify(statsService).invalidateTelemetryStats(owner.organizationId());
    }

    @Test
    void duplicateOrIgnoredEventsDoNotInvalidateTenantCache() throws Exception {
        MediaOwner owner = new MediaOwner(UUID.randomUUID(), UUID.randomUUID().toString());
        PlaybackTelemetryRequest event = new PlaybackTelemetryRequest(UUID.randomUUID(), UUID.randomUUID(),
                1, "PROGRESS", Instant.now(), 10, true, null, null, null);
        String payload = objectMapper.writeValueAsString(
                new PlaybackTelemetryMessage(owner.mediaId(), owner.organizationId(), event));
        when(repository.ingest(owner, event)).thenReturn(IngestResult.DUPLICATE);

        consumer.consume(payload);

        verify(statsService, never()).invalidateTelemetryStats(owner.organizationId());
    }
}
