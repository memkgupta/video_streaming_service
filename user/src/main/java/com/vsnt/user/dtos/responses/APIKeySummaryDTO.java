package com.vsnt.user.dtos.responses;

import java.time.Instant;
import java.util.UUID;

public record APIKeySummaryDTO(UUID accessKey, boolean valid, Instant createdAt) {
}
