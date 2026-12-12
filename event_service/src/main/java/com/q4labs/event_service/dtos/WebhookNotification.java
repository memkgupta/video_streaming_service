package com.q4labs.event_service.dtos;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
@Builder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class WebhookNotification {
    private String id;           // unique event id (VERY important)
    private String eventType;    // MEDIA_PUBLISHED, LIVE_STARTED, etc
    private String source;       // media-service / live-service
    private Instant timestamp;
    private String entityId;     // mediaId / liveId / assetId
    private String userId;       // optional (who triggered)
    private Object data;         // actual payload (event specific)
    private String webhookUrl;

    private String signatureSecret;
}