package com.vsnt.admin_api.dtos;

public record WebhookCreateResponse(
        String id,
        String eventType,
        String callbackUrl,
        String secret) {
}
