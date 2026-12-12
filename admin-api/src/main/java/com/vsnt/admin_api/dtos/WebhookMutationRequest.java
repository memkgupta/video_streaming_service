package com.vsnt.admin_api.dtos;

public record WebhookMutationRequest(String eventType, String callbackUrl) {
}
