package com.vsnt.admin_api.dashboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DashboardMediaEventConsumerTest {
    private final DashboardStatsService statsService = mock(DashboardStatsService.class);
    private final DashboardMediaEventConsumer consumer =
            new DashboardMediaEventConsumer(new ObjectMapper(), statsService);

    @Test
    void onlyStatusLifecycleNotificationsPassTheStreamFilter() {
        assertTrue(consumer.supports("""
                {"eventType":"MEDIA_PROCESSING","mediaId":"%s","orgId":"%s"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID())));
        assertFalse(consumer.supports("""
                {"eventType":"MEDIA_VIEWED","mediaId":"%s","orgId":"%s"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID())));
        assertFalse(consumer.supports("not-json"));
    }

    @Test
    void validNotificationUsesItsTenantAndMediaIdentifiers() {
        String organizationId = UUID.randomUUID().toString();
        String mediaId = UUID.randomUUID().toString();
        String message = """
                {"eventType":"MEDIA_PUBLISHED","mediaId":"%s","orgId":"%s"}
                """.formatted(mediaId, organizationId);

        consumer.consume(message);

        verify(statsService).applyStatusUpdate(organizationId, mediaId, "READY");
    }

    @Test
    void moderationBlockReasonIsPassedToDashboardAsAQualifiedState() {
        String organizationId = UUID.randomUUID().toString();
        String mediaId = UUID.randomUUID().toString();
        String message = """
                {"eventType":"MEDIA_BLOCKED","mediaId":"%s","orgId":"%s",
                 "data":{"blockReason":"MODERATION","message":"Moderation violation"}}
                """.formatted(mediaId, organizationId);

        consumer.consume(message);

        verify(statsService).applyStatusUpdate(organizationId, mediaId, "BLOCKED:MODERATION");
    }
}
