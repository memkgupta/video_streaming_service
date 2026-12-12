package com.q4labs.event_service.util;

import com.q4labs.event_service.dtos.WebhookNotification;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the public webhook body. Internal delivery fields such as
 * {@code webhookUrl} and {@code signatureSecret} must never leave the service,
 * so the payload is assembled explicitly instead of serializing the whole
 * {@link WebhookNotification}.
 *
 * <p>The returned map keeps insertion order, which makes the serialized body
 * (and therefore the HMAC signature) deterministic.</p>
 */
public final class WebhookPayloads {

    private WebhookPayloads() {
    }

    public static Map<String, Object> from(WebhookNotification notification) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", notification.getId());
        payload.put("eventType", notification.getEventType());
        payload.put("source", notification.getSource());
        payload.put("timestamp", notification.getTimestamp());
        payload.put("entityId", notification.getEntityId());
        payload.put("userId", notification.getUserId());
        payload.put("data", notification.getData());
        return payload;
    }
}
