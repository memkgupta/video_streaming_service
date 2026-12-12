package com.vsnt.admin_api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.client.UserApiClient;
import com.vsnt.admin_api.dashboard.DashboardStatsService;
import com.vsnt.admin_api.config.RequestIdFilter;
import com.vsnt.admin_api.config.DashboardOrganizationContextFilter;
import com.vsnt.admin_api.dtos.ApiCredentialResponse;
import com.vsnt.admin_api.dtos.ApiCredentialSummary;
import com.vsnt.admin_api.dtos.WebhookCreateResponse;
import com.vsnt.admin_api.dtos.WebhookMutationRequest;
import com.vsnt.admin_api.dtos.WebhookPage;
import com.vsnt.admin_api.dtos.WebhookSummary;
import com.vsnt.admin_api.dtos.OrganizationResponse;
import com.vsnt.admin_api.dtos.DashboardQuickStats;
import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.net.InetAddress;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminDashboardControllerTest {
    @Mock
    private UserApiClient userApiClient;
    @Mock
    private WebhookCallbackUrlPolicy callbackUrlPolicy;
    @Mock
    private DashboardStatsService dashboardStatsService;

    private AdminDashboardController controller;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        controller = new AdminDashboardController(userApiClient, callbackUrlPolicy, dashboardStatsService);
        request = new MockHttpServletRequest();
        request.setAttribute(RequestIdFilter.ATTRIBUTE, "req-test");
    }

    @Test
    void quickStatsUsesGatewayVerifiedOrganizationContextAndIsNoStore() {
        java.util.UUID organizationId = java.util.UUID.randomUUID();
        DashboardQuickStats stats = new DashboardQuickStats(4, 1, 2, 1, 3, List.of(), 1024, 12.5);
        request.setAttribute(DashboardOrganizationContextFilter.ORGANIZATION_ID_ATTRIBUTE, organizationId.toString());
        when(dashboardStatsService.getQuickStats(organizationId.toString())).thenReturn(stats);

        ResponseEntity<DashboardQuickStats> response = controller.getDashboardQuickStats(request);

        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(stats, response.getBody());
        verify(dashboardStatsService).getQuickStats(organizationId.toString());
        verifyNoInteractions(userApiClient);
    }

    @Test
    void quickStatsRejectsMissingGatewayOrganizationContext() {
        assertThrows(com.vsnt.admin_api.exceptions.AdminApiException.class,
                () -> controller.getDashboardQuickStats(request));
        verifyNoInteractions(dashboardStatsService);
    }

    @Test
    void credentialCreationIsNoStoreAndForwardsOnlySessionCredentialToDomainClient() {
        when(userApiClient.createApiCredential("Bearer session", "req-test"))
                .thenReturn(new ApiCredentialResponse("public-id", "one-time-secret"));

        ResponseEntity<ApiCredentialResponse> response = controller.createCredential("Bearer session", request);

        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals("one-time-secret", response.getBody().secretKey());
        verify(userApiClient).createApiCredential("Bearer session", "req-test");
    }

    @Test
    void credentialListingDoesNotSerializeSecretMaterial() throws Exception {
        when(userApiClient.listApiCredentials("Bearer session", "req-test"))
                .thenReturn(List.of(new ApiCredentialSummary(java.util.UUID.randomUUID(), true, null)));

        ResponseEntity<List<ApiCredentialSummary>> response = controller.listCredentials("Bearer session", request);
        String json = new ObjectMapper().writeValueAsString(response.getBody());

        assertFalse(json.contains("secret"));
        assertTrue(json.contains("accessKey"));
    }

    @Test
    void webhookPaginationIsBoundedBeforeCallingTheDomainService() {
        assertThrows(IllegalArgumentException.class,
                () -> controller.listWebhooks(0, 101, "Bearer session", request));
        verifyNoInteractions(userApiClient);
    }

    @Test
    void validWebhookPaginationUsesZeroBasedPageAndIsNoStore() {
        when(userApiClient.listWebhooks(2, 25, "Bearer session", "req-test"))
                .thenReturn(new WebhookPage(0, true, false, 2, List.of()));

        ResponseEntity<WebhookPage> response = controller.listWebhooks(2, 25, "Bearer session", request);

        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(2, response.getBody().page());
        verify(userApiClient).listWebhooks(2, 25, "Bearer session", "req-test");
    }

    @Test
    void webhookCreationValidatesCallbackAndReturnsOneTimeSecretNoStore() {
        String callbackUrl = "https://hooks.example.test/assets";
        WebhookMutationRequest requestBody = new WebhookMutationRequest("MEDIA_PUBLISHED", callbackUrl);
        when(callbackUrlPolicy.validateAndResolve(callbackUrl)).thenReturn(validated(callbackUrl));
        when(userApiClient.createWebhook(requestBody, "Bearer session", "req-test"))
                .thenReturn(new WebhookCreateResponse("hook-1", "MEDIA_PUBLISHED", callbackUrl, "whsec-once"));

        ResponseEntity<WebhookCreateResponse> response = controller.createWebhook(
                requestBody, "Bearer session", request);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals("whsec-once", response.getBody().secret());
        verify(userApiClient).createWebhook(requestBody, "Bearer session", "req-test");
    }

    @Test
    void webhookUpdateForwardsValidatedCallbackAndUsesNoStore() {
        String callbackUrl = "https://hooks.example.test/new";
        WebhookMutationRequest requestBody = new WebhookMutationRequest("LIVE_ENDED", callbackUrl);
        when(callbackUrlPolicy.validateAndResolve(callbackUrl)).thenReturn(validated(callbackUrl));
        when(userApiClient.updateWebhook("hook-1", requestBody, "Bearer session", "req-test"))
                .thenReturn(new WebhookSummary("hook-1", "LIVE_ENDED", callbackUrl, true, null));

        ResponseEntity<WebhookSummary> response = controller.updateWebhook(
                "hook-1", requestBody, "Bearer session", request);

        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(callbackUrl, response.getBody().callbackUrl());
        verify(userApiClient).updateWebhook("hook-1", requestBody, "Bearer session", "req-test");
    }

    @Test
    void unsupportedWebhookEventIsRejectedBeforeCallingTheDomainService() {
        assertThrows(IllegalArgumentException.class, () -> controller.createWebhook(
                new WebhookMutationRequest("NOT_AN_EVENT", "https://hooks.example.test/callback"),
                "Bearer session", request));
        verifyNoInteractions(userApiClient, callbackUrlPolicy);
    }

    private static WebhookCallbackUrlPolicy.ValidatedCallback validated(String callbackUrl) {
        try {
            return new WebhookCallbackUrlPolicy.ValidatedCallback(
                    URI.create(callbackUrl), "hooks.example.test",
                    List.of(InetAddress.getByAddress(new byte[] {(byte) 93, (byte) 184, (byte) 216, 34})));
        } catch (java.net.UnknownHostException e) {
            throw new AssertionError(e);
        }
    }
}
