package com.vsnt.ai_service.services;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GatewayTenantVerifierTest {

    private final GatewayTenantVerifier verifier = new GatewayTenantVerifier("gateway-secret");

    @Test
    void acceptsOnlyTheConfiguredGatewayProof() {
        verifier.verify("gateway-secret");

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> verifier.verify("client-value"));
        assertEquals(401, exception.getStatusCode().value());
    }

    @Test
    void requiresAConfiguredSecret() {
        assertThrows(IllegalStateException.class, () -> new GatewayTenantVerifier(" "));
    }
}
