package com.vsnt.user.controllers;

import com.vsnt.user.entities.APIKey;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.services.APIKeyService;
import com.vsnt.user.services.WebhookService;
import com.vsnt.user.utils.encryption.WebhookSecretUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthorisationControllerTest {
    @Mock
    private APIKeyService apiKeyService;
    @Mock
    private WebhookService webhookService;
    @Mock
    private WebhookSecretUtil webhookSecretUtil;

    @Test
    void invalidCredentialReturnsGatewayValidationFailureInsteadOfServerError() {
        AuthorisationController controller = new AuthorisationController(
                apiKeyService, webhookService, webhookSecretUtil);
        UUID accessKey = UUID.randomUUID();
        when(apiKeyService.findByAccessKeyAndSecret(accessKey, "invalid-secret"))
                .thenReturn(null);

        ResponseEntity<?> response = controller.apiKeyAuth(accessKey, "invalid-secret");

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("roles", java.util.List.of(), "valid", false), response.getBody());
    }

    @Test
    void validCredentialReturnsTrustedOrganizationValidationResult() {
        AuthorisationController controller = new AuthorisationController(
                apiKeyService, webhookService, webhookSecretUtil);
        UUID accessKey = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        Organisation organization = new Organisation();
        organization.setId(organizationId);
        APIKey apiKey = new APIKey();
        apiKey.setOrganisation(organization);
        when(apiKeyService.findByAccessKeyAndSecret(accessKey, "valid-secret"))
                .thenReturn(apiKey);

        ResponseEntity<?> response = controller.apiKeyAuth(accessKey, "valid-secret");

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("orgId", organizationId.toString(), "roles", java.util.List.of(), "valid", true),
                response.getBody());
    }
}
