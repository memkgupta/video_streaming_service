package com.vsnt.admin_api.controller;

import com.vsnt.admin_api.client.UserApiClient;
import com.vsnt.admin_api.config.RequestIdFilter;
import com.vsnt.admin_api.config.DashboardOrganizationContextFilter;
import com.vsnt.admin_api.dtos.ApiCredentialResponse;
import com.vsnt.admin_api.dtos.ApiCredentialSummary;
import com.vsnt.admin_api.dtos.CreateOrganizationRequest;
import com.vsnt.admin_api.dtos.OrganizationResponse;
import com.vsnt.admin_api.dtos.WebhookPage;
import com.vsnt.admin_api.dtos.WebhookCreateResponse;
import com.vsnt.admin_api.dtos.WebhookMutationRequest;
import com.vsnt.admin_api.dtos.WebhookSummary;
import com.vsnt.admin_api.dtos.DashboardQuickStats;
import com.vsnt.admin_api.dashboard.DashboardStatsService;
import com.vsnt.admin_api.exceptions.AdminApiException;
import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import com.vsnt.common_lib.security.WebhookEventTypes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
@SecurityRequirement(name = "bearerAuth")
public class AdminDashboardController {
    private static final int MAX_PAGE_SIZE = 100;

    private final UserApiClient userApiClient;
    private final WebhookCallbackUrlPolicy callbackUrlPolicy;
    private final DashboardStatsService dashboardStatsService;

    public AdminDashboardController(UserApiClient userApiClient,
                                    WebhookCallbackUrlPolicy callbackUrlPolicy,
                                    DashboardStatsService dashboardStatsService) {
        this.userApiClient = userApiClient;
        this.callbackUrlPolicy = callbackUrlPolicy;
        this.dashboardStatsService = dashboardStatsService;
    }

    @GetMapping("/dashboard/quick-stats")
    @Operation(summary = "Get tenant-scoped dashboard asset, playback, and traffic analytics")
    public ResponseEntity<DashboardQuickStats> getDashboardQuickStats(
            HttpServletRequest request) {
        String organizationId = (String) request.getAttribute(
                DashboardOrganizationContextFilter.ORGANIZATION_ID_ATTRIBUTE);
        if (organizationId == null) {
            throw new AdminApiException(403, "organization_required", false);
        }
        return noStore(dashboardStatsService.getQuickStats(organizationId));
    }

    @GetMapping("/organization")
    @Operation(summary = "Get the current user's organization")
    public ResponseEntity<OrganizationResponse> getOrganization(
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        return noStore(userApiClient.getOrganization(authorization, requestId(request)));
    }

    @PostMapping("/organization")
    @Operation(summary = "Create the current user's organization")
    public ResponseEntity<OrganizationResponse> createOrganization(
            @RequestBody CreateOrganizationRequest body,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        if (body == null || body.name() == null || body.name().isBlank() || body.name().length() > 200) {
            throw new IllegalArgumentException("Invalid organization name");
        }
        return noStore(userApiClient.createOrganization(
                new CreateOrganizationRequest(body.name().trim()), authorization, requestId(request)));
    }

    @GetMapping("/api-credentials")
    @Operation(summary = "List API credential metadata without secret material")
    public ResponseEntity<List<ApiCredentialSummary>> listCredentials(
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        return noStore(userApiClient.listApiCredentials(authorization, requestId(request)));
    }

    @PostMapping("/api-credentials")
    @Operation(summary = "Create an API credential; secret material is returned only once")
    public ResponseEntity<ApiCredentialResponse> createCredential(
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        return noStore(userApiClient.createApiCredential(authorization, requestId(request)));
    }

    @DeleteMapping("/api-credentials/{accessKey}")
    @Operation(summary = "Revoke an API credential owned by the current organization")
    public ResponseEntity<Void> revokeCredential(
            @PathVariable UUID accessKey,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        userApiClient.revokeApiCredential(accessKey, authorization, requestId(request));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/webhooks")
    @Operation(summary = "List current-organization webhook subscriptions")
    public ResponseEntity<WebhookPage> listWebhooks(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int limit,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        if (page < 0 || limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Invalid pagination parameters");
        }
        return noStore(userApiClient.listWebhooks(page, limit, authorization, requestId(request)));
    }

    @PostMapping("/webhooks")
    @Operation(summary = "Create a webhook subscription for the current organization")
    public ResponseEntity<WebhookCreateResponse> createWebhook(
            @RequestBody WebhookMutationRequest body,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        WebhookMutationRequest validated = validateWebhookRequest(body);
        return noStore(userApiClient.createWebhook(
                validated, authorization, requestId(request)));
    }

    @GetMapping("/webhooks/{id}")
    @Operation(summary = "Get a webhook subscription owned by the current organization")
    public ResponseEntity<WebhookSummary> getWebhook(
            @PathVariable String id,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        return noStore(userApiClient.getWebhook(id, authorization, requestId(request)));
    }

    @PutMapping("/webhooks/{id}")
    @Operation(summary = "Update a webhook subscription owned by the current organization")
    public ResponseEntity<WebhookSummary> updateWebhook(
            @PathVariable String id,
            @RequestBody WebhookMutationRequest body,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        WebhookMutationRequest validated = validateWebhookRequest(body);
        return noStore(userApiClient.updateWebhook(
                id, validated, authorization, requestId(request)));
    }

    @DeleteMapping("/webhooks/{id}")
    @Operation(summary = "Delete a webhook subscription owned by the current organization")
    public ResponseEntity<Void> deleteWebhook(
            @PathVariable String id,
            @RequestHeader("Authorization") String authorization,
            HttpServletRequest request) {
        userApiClient.deleteWebhook(id, authorization, requestId(request));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Pragma", "no-cache").body(body);
    }

    private static String requestId(HttpServletRequest request) {
        Object requestId = request.getAttribute(RequestIdFilter.ATTRIBUTE);
        return requestId == null ? "unavailable" : requestId.toString();
    }

    private WebhookMutationRequest validateWebhookRequest(WebhookMutationRequest body) {
        if (body == null || body.eventType() == null || body.eventType().isBlank()
                || body.eventType().length() > 100) {
            throw new IllegalArgumentException("Invalid webhook event type");
        }
        String eventType = body.eventType().trim();
        if (!WebhookEventTypes.isSupported(eventType)) {
            throw new IllegalArgumentException("Unsupported webhook event type");
        }
        String callbackUrl = callbackUrlPolicy.validateAndResolve(body.callbackUrl())
                .uri().toASCIIString();
        return new WebhookMutationRequest(eventType, callbackUrl);
    }
}
