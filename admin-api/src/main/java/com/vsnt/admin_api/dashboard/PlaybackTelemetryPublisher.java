package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.MediaOwner;
import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class PlaybackTelemetryPublisher {
    private final KafkaTemplate<Object, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final PlaybackTelemetryRepository repository;
    private final String topic;
    private final Duration publishTimeout;

    public PlaybackTelemetryPublisher(KafkaTemplate<Object, Object> kafkaTemplate,
                                      ObjectMapper objectMapper,
                                      PlaybackTelemetryRepository repository,
                                      @Value("${app.playback-telemetry.kafka.topic:playback-telemetry}") String topic,
                                      @Value("${app.playback-telemetry.kafka.publish-timeout:3s}") Duration publishTimeout) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.repository = repository;
        this.topic = topic;
        this.publishTimeout = publishTimeout;
    }

    /** Returns only after Kafka confirms the event, so an HTTP 202 means queued. */
    public void enqueue(MediaOwner owner, PlaybackTelemetryRequest event) {
        repository.validateForQueue(event);
        final String payload;
        try {
            payload = objectMapper.writeValueAsString(
                    new PlaybackTelemetryMessage(owner.mediaId(), owner.organizationId(), event));
        } catch (JsonProcessingException e) {
            throw new TelemetryQueueUnavailableException(e);
        }

        try {
            kafkaTemplate.send(topic, event.sessionId().toString(), payload)
                    .get(publishTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TelemetryQueueUnavailableException(e);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            throw new TelemetryQueueUnavailableException(e);
        }
    }

    public static final class TelemetryQueueUnavailableException extends RuntimeException {
        public TelemetryQueueUnavailableException(Throwable cause) { super(cause); }
    }
}
