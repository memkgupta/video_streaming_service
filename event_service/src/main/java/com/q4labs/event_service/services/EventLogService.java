package com.q4labs.event_service.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.q4labs.event_service.entities.EventLog;
import com.q4labs.event_service.repositories.EventLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EventLogService {
    private static final Logger logger = LoggerFactory.getLogger(EventLogService.class);

    private final EventLogRepository repository;
    private final ObjectMapper objectMapper;

    public EventLog saveEvent(Object event, String orgId,String eventType) {
        final String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            logger.error("Failed to serialize event type {} for organization {}", eventType, orgId, e);
            throw new IllegalArgumentException("Failed to serialize event payload", e);
        }

        // Event DTOs currently have no producer-assigned event ID. Use the log
        // ID as a stable event ID so consumers never publish a null event ID.
        String eventId = UUID.randomUUID().toString();
        EventLog savedEvent = repository.save(
                EventLog.builder()
                        .eventId(eventId)
                        .orgId(orgId)
                        .eventType(eventType)
                        .payload(payload)
                        .createdAt(Instant.now())
                        .build()
        );
        logger.debug("Saved event {} of type {} for organization {}", savedEvent.getEventId(), eventType, orgId);
        return savedEvent;
    }
}
