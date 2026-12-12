package com.vsnt.admin_api.dtos;

import java.time.Instant;
import java.util.UUID;

public record ApiCredentialSummary(UUID accessKey, boolean valid, Instant createdAt) {
}
