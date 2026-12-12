package com.vsnt.user.dtos.responses;

import java.time.Instant;
import java.util.UUID;

public record OrganisationSummaryDTO(UUID id, String name, Instant createdAt, Instant updatedAt) {
}
