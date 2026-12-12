package com.vsnt.admin_api.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.vsnt.admin_api.dtos.ApiCredentialResponse;
import com.vsnt.admin_api.dtos.ApiCredentialSummary;
import com.vsnt.admin_api.dtos.CreateOrganizationRequest;
import com.vsnt.admin_api.dtos.OrganizationResponse;
import com.vsnt.admin_api.dtos.WebhookPage;
import com.vsnt.admin_api.dtos.WebhookCreateResponse;
import com.vsnt.admin_api.dtos.WebhookMutationRequest;
import com.vsnt.admin_api.dtos.WebhookSummary;
import com.vsnt.admin_api.exceptions.AdminApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Component
public class UserApiClient {
    private final RestClient restClient;
    private final String userApiBaseUrl;
    private final String userManagementApiBaseUrl;

    public UserApiClient(RestClient userApiRestClient,
                         @Value("${app.downstream.user-api-base-url}") String userApiBaseUrl,
                         @Value("${app.downstream.user-management-api-base-url}") String userManagementApiBaseUrl) {
        this.restClient = userApiRestClient;
        this.userApiBaseUrl = validateBaseUrl(
                userApiBaseUrl, "app.downstream.user-api-base-url");
        this.userManagementApiBaseUrl = validateBaseUrl(
                userManagementApiBaseUrl, "app.downstream.user-management-api-base-url");
    }

    private static String validateBaseUrl(String configuredUrl, String propertyName) {
        if (configuredUrl == null || configuredUrl.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        try {
            URI configuredBase = URI.create(configuredUrl.trim());
            if (configuredBase.getHost() == null
                    || configuredBase.getUserInfo() != null
                    || configuredBase.getQuery() != null
                    || configuredBase.getFragment() != null
                    || !("http".equalsIgnoreCase(configuredBase.getScheme())
                    || "https".equalsIgnoreCase(configuredBase.getScheme()))) {
                throw new IllegalStateException(propertyName + " is invalid");
            }
            return configuredBase.toASCIIString().replaceAll("/+$", "");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(propertyName + " is invalid", e);
        }
    }

    public OrganizationResponse getOrganization(String authorization, String requestId) {
        UserOrganization upstream = get("/v1/organisation/me", authorization, requestId, UserOrganization.class);
        return new OrganizationResponse(upstream.id(), upstream.name());
    }

    public OrganizationResponse createOrganization(CreateOrganizationRequest request,
                                                    String authorization,
                                                    String requestId) {
        UserOrganization upstream = post("/v1/organisation", request, authorization, requestId, UserOrganization.class);
        return new OrganizationResponse(upstream.id(), upstream.name());
    }

    public List<ApiCredentialSummary> listApiCredentials(String authorization, String requestId) {
        return get(URI.create(userManagementApiBaseUrl + "/internal/v1/api-credentials"), authorization, requestId,
                new ParameterizedTypeReference<>() { });
    }

    public ApiCredentialResponse createApiCredential(String authorization, String requestId) {
        return post(URI.create(userManagementApiBaseUrl + "/internal/v1/api-credentials"), null,
                authorization, requestId, ApiCredentialResponse.class);
    }

    public void revokeApiCredential(UUID accessKey, String authorization, String requestId) {
        delete(URI.create(userManagementApiBaseUrl + "/internal/v1/api-credentials/" + accessKey),
                authorization, requestId);
    }

    public WebhookPage listWebhooks(int page, int limit, String authorization, String requestId) {
        URI uri = UriComponentsBuilder.fromUriString(userManagementApiBaseUrl + "/internal/v1/webhooks")
                .queryParam("page", page)
                .queryParam("limit", limit)
                .build(true)
                .toUri();
        UserWebhookPage upstream = get(uri, authorization, requestId, UserWebhookPage.class);
        List<WebhookSummary> data = upstream.data() == null ? List.of() : upstream.data().stream()
                .map(item -> new WebhookSummary(item.id(), item.eventType(), item.callbackUrl(), item.active(), item.createdAt()))
                .toList();
        return new WebhookPage(upstream.total(), upstream.hasPrevious(), upstream.hasNext(), upstream.page(), data);
    }

    public WebhookCreateResponse createWebhook(WebhookMutationRequest request,
                                               String authorization,
                                               String requestId) {
        UserWebhook upstream = postWebhook("/internal/v1/webhooks/register", request,
                authorization, requestId, UserWebhook.class);
        return new WebhookCreateResponse(upstream.id(), upstream.eventType(),
                request.callbackUrl(), upstream.secret());
    }

    public WebhookSummary getWebhook(String id, String authorization, String requestId) {
        UserWebhook upstream = get(URI.create(userManagementApiBaseUrl + "/internal/v1/webhooks/" + encodePathSegment(id)),
                authorization, requestId, UserWebhook.class);
        return new WebhookSummary(upstream.id(), upstream.eventType(), upstream.callbackUrl(), upstream.active(), upstream.createdAt());
    }

    public WebhookSummary updateWebhook(String id,
                                        WebhookMutationRequest request,
                                        String authorization,
                                        String requestId) {
        UserWebhook upstream = putWebhook("/internal/v1/webhooks/" + encodePathSegment(id), request,
                authorization, requestId, UserWebhook.class);
        return new WebhookSummary(upstream.id(), upstream.eventType(), upstream.callbackUrl(),
                upstream.active(), upstream.createdAt());
    }

    public void deleteWebhook(String id, String authorization, String requestId) {
        delete(URI.create(userManagementApiBaseUrl + "/internal/v1/webhooks/" + encodePathSegment(id)), authorization, requestId);
    }

    private <T> T get(String path, String authorization, String requestId, Class<T> responseType) {
        return get(URI.create(userApiBaseUrl + path), authorization, requestId, responseType);
    }

    private <T> T get(URI uri, String authorization, String requestId, Class<T> responseType) {
        try {
            return restClient.get().uri(uri)
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private <T, R> R postWebhook(String path, T body, String authorization,
                                 String requestId, Class<R> responseType) {
        try {
            return restClient.post()
                    .uri(URI.create(userManagementApiBaseUrl + path))
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId)
                    .body(body)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private <T, R> R putWebhook(String path, T body, String authorization,
                                String requestId, Class<R> responseType) {
        try {
            return restClient.put()
                    .uri(URI.create(userManagementApiBaseUrl + path))
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId)
                    .body(body)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private <T> T get(URI uri, String authorization, String requestId,
                      ParameterizedTypeReference<T> responseType) {
        try {
            return restClient.get().uri(uri)
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private <T, R> R post(String path, T body, String authorization, String requestId, Class<R> responseType) {
        return post(URI.create(userApiBaseUrl + path), body, authorization, requestId, responseType);
    }

    private <T, R> R post(URI uri, T body, String authorization, String requestId, Class<R> responseType) {
        try {
            RestClient.RequestBodySpec request = restClient.post()
                    .uri(uri)
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId);
            RestClient.ResponseSpec response = body == null
                    ? request.retrieve()
                    : request.body(body).retrieve();
            return response.body(responseType);
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private void delete(String path, String authorization, String requestId) {
        delete(URI.create(userApiBaseUrl + path), authorization, requestId);
    }

    private void delete(URI uri, String authorization, String requestId) {
        try {
            restClient.delete().uri(uri)
                    .header("Authorization", authorization)
                    .header("X-Request-ID", requestId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw mapUpstreamStatus(e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new AdminApiException(503, "dependency_unavailable", true);
        } catch (RestClientException e) {
            throw new AdminApiException(502, "dependency_error", true);
        }
    }

    private static AdminApiException mapUpstreamStatus(HttpStatusCode status) {
        int value = status.value();
        if (value >= 500) return new AdminApiException(502, "dependency_error", true);
        if (value == 429) return new AdminApiException(429, "upstream_rate_limited", true);
        if (value == 404) return new AdminApiException(404, "not_found", false);
        if (value == 403) return new AdminApiException(403, "forbidden", false);
        if (value == 401) return new AdminApiException(401, "unauthorized", false);
        if (value == 409) return new AdminApiException(409, "conflict", false);
        if (value == 400) return new AdminApiException(400, "invalid_request", false);
        return new AdminApiException(502, "dependency_error", true);
    }

    private static String encodePathSegment(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record UserOrganization(UUID id, String name, String adminId) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record UserWebhook(String id, String eventType, String callbackUrl, boolean active,
                               java.time.Instant createdAt, String secret) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record UserWebhookPage(long total, boolean hasPrevious, boolean hasNext, int page,
                                   List<UserWebhook> data) { }
}
