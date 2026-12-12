package com.vsnt.admin_api.dtos;

import java.util.Map;

public record ErrorResponse(
        String code,
        String message,
        String requestId,
        boolean retryable,
        Map<String, String> fieldErrors) {
}
