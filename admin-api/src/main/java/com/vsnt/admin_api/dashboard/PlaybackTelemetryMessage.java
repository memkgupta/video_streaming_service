package com.vsnt.admin_api.dashboard;

import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;

import java.util.UUID;

/** Trusted queue envelope; tenant and media identifiers are derived from the verified delivery token. */
public record PlaybackTelemetryMessage(UUID mediaId, String organizationId, PlaybackTelemetryRequest event) { }
