package com.vsnt.admin_api.dtos;

import java.time.Instant;

public record WebhookSummary(
        String id,
        String eventType,
        String callbackUrl,
        boolean active,
        Instant createdAt) {
}
