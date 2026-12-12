package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.MediaOwner;
import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlaybackTelemetryPublisherTest {
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafkaTemplate = mock(KafkaTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final PlaybackTelemetryRepository repository = mock(PlaybackTelemetryRepository.class);
    private final PlaybackTelemetryPublisher publisher =
            new PlaybackTelemetryPublisher(kafkaTemplate, objectMapper, repository, "playback-telemetry",
                    java.time.Duration.ofSeconds(2));

    @Test
    void publishesValidatedEventKeyedBySessionAndTrustedOwner() throws Exception {
        MediaOwner owner = new MediaOwner(UUID.randomUUID(), UUID.randomUUID().toString());
        PlaybackTelemetryRequest event = new PlaybackTelemetryRequest(UUID.randomUUID(), UUID.randomUUID(),
                0, "START", Instant.now(), 0, true, "desktop", null, null);
        when(kafkaTemplate.send(eq("playback-telemetry"), eq(event.sessionId().toString()), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        publisher.enqueue(owner, event);

        verify(repository).validateForQueue(event);
        org.mockito.ArgumentCaptor<String> payload = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(eq("playback-telemetry"), eq(event.sessionId().toString()), payload.capture());
        var queued = objectMapper.readValue(payload.getValue(), PlaybackTelemetryMessage.class);
        org.junit.jupiter.api.Assertions.assertEquals(owner.mediaId(), queued.mediaId());
        org.junit.jupiter.api.Assertions.assertEquals(owner.organizationId(), queued.organizationId());
        org.junit.jupiter.api.Assertions.assertEquals(event.eventId(), queued.event().eventId());
    }
}
