package com.vsnt.ai_service.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class GatewayTenantVerifier {

    private final String gatewaySecret;

    public GatewayTenantVerifier(@Value("${ai.gateway.shared-secret:}") String gatewaySecret) {
        if (gatewaySecret == null || gatewaySecret.isBlank()) {
            throw new IllegalStateException(
                    "AI_GATEWAY_SHARED_SECRET must be configured before ai-service can start"
            );
        }
        this.gatewaySecret = gatewaySecret;
    }

    public void verify(String suppliedSecret) {
        if (suppliedSecret == null || suppliedSecret.isBlank()
                || !MessageDigest.isEqual(
                gatewaySecret.getBytes(StandardCharsets.UTF_8),
                suppliedSecret.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Trusted gateway context is required");
        }
    }
}
