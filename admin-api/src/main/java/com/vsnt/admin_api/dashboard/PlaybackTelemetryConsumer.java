package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.MediaOwner;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

@Component
public class PlaybackTelemetryConsumer {
    private final ObjectMapper objectMapper;
    private final PlaybackTelemetryRepository repository;
    private final DashboardStatsService statsService;

    public PlaybackTelemetryConsumer(ObjectMapper objectMapper,
                                     PlaybackTelemetryRepository repository,
                                     DashboardStatsService statsService) {
        this.objectMapper = objectMapper;
        this.repository = repository;
        this.statsService = statsService;
    }

    @KafkaListener(topics = "${app.playback-telemetry.kafka.topic:playback-telemetry}",
            groupId = "${app.playback-telemetry.kafka.group-id:admin-playback-telemetry}")
    public void consume(String payload) throws IOException {
        PlaybackTelemetryMessage message = objectMapper.readValue(payload, PlaybackTelemetryMessage.class);
        if (message.mediaId() == null || message.organizationId() == null || message.event() == null) {
            throw new IllegalArgumentException("Playback telemetry queue message is incomplete");
        }
        UUID.fromString(message.organizationId());

        MediaOwner owner = new MediaOwner(message.mediaId(), message.organizationId());
        PlaybackTelemetryRepository.IngestResult result = repository.ingest(owner, message.event());
        if (result == PlaybackTelemetryRepository.IngestResult.ACCEPTED) {
            statsService.invalidateTelemetryStats(owner.organizationId());
        }
    }
}
