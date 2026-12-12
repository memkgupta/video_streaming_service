package com.vsnt.admin_api.dtos;

import java.util.List;

public record WebhookPage(
        long total,
        boolean hasPrevious,
        boolean hasNext,
        int page,
        List<WebhookSummary> data) {
}
