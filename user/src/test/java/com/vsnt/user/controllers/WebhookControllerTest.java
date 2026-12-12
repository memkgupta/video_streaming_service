package com.vsnt.user.controllers;

import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import com.vsnt.user.dtos.requests.CreateWebhookRequest;
import com.vsnt.user.dtos.responses.WebhookResponse;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.entities.Webhook;
import com.vsnt.user.services.OrganisationService;
import com.vsnt.user.services.UserSessionIdentityService;
import com.vsnt.user.services.WebhookService;
import com.vsnt.user.utils.encryption.WebhookSecretUtil;
import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.UUID;
import java.net.URI;
import java.net.InetAddress;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookControllerTest {
    @Mock
    private WebhookService webhookService;
    @Mock
    private OrganisationService organisationService;
    @Mock
    private WebhookSecretUtil webhookSecretUtil;
    @Mock
    private UserSessionIdentityService identityService;
    @Mock
    private WebhookCallbackUrlPolicy callbackUrlPolicy;

    @InjectMocks
    private WebhookController controller;

    @Test
    void guessedWebhookIdCannotReadOrDeleteAnotherOrganizationsSubscription() {
        String authorization = "Bearer valid-session";
        UUID ownerOrganizationId = UUID.randomUUID();
        Organisation ownerOrganization = new Organisation();
        ownerOrganization.setId(ownerOrganizationId);
        Webhook otherOrganizationsWebhook = new Webhook();
        otherOrganizationsWebhook.setId("subscription-id");
        otherOrganizationsWebhook.setOrgId(UUID.randomUUID().toString());

        when(identityService.requireUserId(authorization)).thenReturn("user-a");
        when(organisationService.findByAdmin("user-a")).thenReturn(ownerOrganization);
        when(webhookService.getSubscription("subscription-id")).thenReturn(otherOrganizationsWebhook);

        ResponseEntity<?> getResponse = controller.getWebhook("subscription-id", authorization);
        ResponseEntity<?> deleteResponse = controller.delete("subscription-id", authorization);

        assertEquals(404, getResponse.getStatusCode().value());
        assertEquals(404, deleteResponse.getStatusCode().value());
        verify(identityService, org.mockito.Mockito.times(2)).requireUserId(authorization);
        verify(organisationService, org.mockito.Mockito.times(2)).findByAdmin("user-a");
        verify(webhookService, org.mockito.Mockito.times(2)).getSubscription("subscription-id");
        verify(webhookService, never()).deleteSubscription("subscription-id");
    }

    @Test
    void creationDerivesOrganizationFromVerifiedSessionAndReturnsSecretNoStore() throws Exception {
        String authorization = "Bearer valid-session";
        UUID organizationId = UUID.randomUUID();
        Organisation organization = new Organisation();
        organization.setId(organizationId);
        String callbackUrl = "https://hooks.example.test/assets";
        CreateWebhookRequest body = new CreateWebhookRequest();
        body.setOrgId("attacker-selected-org");
        body.setEventType("MEDIA_PUBLISHED");
        body.setCallbackUrl(callbackUrl);

        when(identityService.requireUserId(authorization)).thenReturn("user-a");
        when(organisationService.findByAdmin("user-a")).thenReturn(organization);
        when(callbackUrlPolicy.validateAndResolve(callbackUrl)).thenReturn(
                validated(callbackUrl));
        when(webhookService.create(body)).thenReturn(WebhookResponse.builder()
                .id("subscription-id").eventType("MEDIA_PUBLISHED").secret("whsec-once").build());

        ResponseEntity<WebhookResponse> response = controller.register(body, authorization);

        assertEquals(organizationId.toString(), body.getOrgId());
        assertEquals("whsec-once", response.getBody().getSecret());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        verify(webhookService).create(body);
    }

    @Test
    void updateCannotModifyAnotherOrganizationsSubscription() {
        String authorization = "Bearer valid-session";
        Organisation organization = new Organisation();
        organization.setId(UUID.randomUUID());
        Webhook otherOrganizationWebhook = new Webhook();
        otherOrganizationWebhook.setId("subscription-id");
        otherOrganizationWebhook.setOrgId(UUID.randomUUID().toString());
        CreateWebhookRequest body = new CreateWebhookRequest();
        body.setEventType("MEDIA_PUBLISHED");
        body.setCallbackUrl("https://hooks.example.test/assets");

        when(identityService.requireUserId(authorization)).thenReturn("user-a");
        when(organisationService.findByAdmin("user-a")).thenReturn(organization);
        when(webhookService.getSubscription("subscription-id")).thenReturn(otherOrganizationWebhook);

        ResponseEntity<?> response = controller.update("subscription-id", body, authorization);

        assertEquals(404, response.getStatusCode().value());
        verify(callbackUrlPolicy, never()).validateAndResolve(body.getCallbackUrl());
        verify(webhookService, never()).updateSubscription(body, otherOrganizationWebhook);
    }

    private static WebhookCallbackUrlPolicy.ValidatedCallback validated(String callbackUrl) {
        try {
            return new WebhookCallbackUrlPolicy.ValidatedCallback(URI.create(callbackUrl),
                    "hooks.example.test", List.of(InetAddress.getByAddress(
                    new byte[] {(byte) 93, (byte) 184, (byte) 216, 34})));
        } catch (java.net.UnknownHostException e) {
            throw new AssertionError(e);
        }
    }
}
