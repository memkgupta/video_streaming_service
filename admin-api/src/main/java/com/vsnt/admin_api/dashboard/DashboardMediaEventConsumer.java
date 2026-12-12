package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DashboardMediaEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(DashboardMediaEventConsumer.class);

    private final ObjectMapper objectMapper;
    private final DashboardStatsService statsService;

    public DashboardMediaEventConsumer(ObjectMapper objectMapper, DashboardStatsService statsService) {
        this.objectMapper = objectMapper;
        this.statsService = statsService;
    }

    public boolean supports(String message) {
        try {
            JsonNode event = objectMapper.readTree(message);
            return DashboardStatsService.statusForEvent(text(event, "eventType")) != null;
        } catch (Exception e) {
            log.warn("Ignoring malformed dashboard media notification");
            return false;
        }
    }

    public void consume(String message) {
        try {
            JsonNode event = objectMapper.readTree(message);
            String eventType = text(event, "eventType");
            String blockReason = text(event.path("data"), "blockReason");
            String status = DashboardStatsService.statusForEvent(eventType, blockReason);
            if (status == null) return;

            String organizationId = text(event, "orgId");
            String mediaId = text(event, "mediaId");
            UUID.fromString(organizationId);
            UUID.fromString(mediaId);
            statsService.applyStatusUpdate(organizationId, mediaId, status);
        } catch (Exception e) {
            // A malformed/unknown notification must not poison the whole partition.
            log.warn("Ignoring malformed or incomplete dashboard media notification");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
