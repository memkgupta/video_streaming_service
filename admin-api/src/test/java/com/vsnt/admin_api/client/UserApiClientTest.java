package com.vsnt.admin_api.client;

import com.vsnt.admin_api.dtos.WebhookMutationRequest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class UserApiClientTest {
    @Test
    void callsGatewayWithBearerAndRequestIdButNeverForwardsCallerIdentityHeaders() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UserApiClient client = new UserApiClient(
                builder.build(), "http://gateway/api/user", "http://user-internal:8080");
        server.expect(requestTo("http://gateway/api/user/v1/organisation/me"))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-1"))
                .andExpect(headerDoesNotExist("X-USER-ID"))
                .andExpect(headerDoesNotExist("X-Org-Id"))
                .andRespond(withSuccess("""
                        {"id":"5f89d970-1ba1-45fb-a4fb-7048f65a9546","name":"Acme","adminId":"user-a"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));

        var organization = client.getOrganization("Bearer signed-session", "req-1");

        assertEquals("Acme", organization.name());
        assertEquals("5f89d970-1ba1-45fb-a4fb-7048f65a9546", organization.id().toString());
        server.verify();
    }

    @Test
    void routesWebhookReadsThroughThePrivateUserServiceAddress() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UserApiClient client = new UserApiClient(
                builder.build(), "http://gateway/api/user", "http://user-internal:8080");
        server.expect(requestTo("http://user-internal:8080/internal/v1/webhooks?page=2&limit=25"))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-2"))
                .andExpect(headerDoesNotExist("X-USER-ID"))
                .andRespond(withSuccess("""
                        {"total":0,"hasPrevious":false,"hasNext":false,"page":2,"data":[]}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));

        var page = client.listWebhooks(2, 25, "Bearer signed-session", "req-2");

        assertEquals(2, page.page());
        assertEquals(0, page.data().size());
        server.verify();
    }

    @Test
    void routesWebhookGetAndDeleteThroughThePrivateUserServiceAddress() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UserApiClient client = new UserApiClient(
                builder.build(), "http://gateway/api/user", "http://user-internal:8080");
        server.expect(requestTo("http://user-internal:8080/internal/v1/webhooks/subscription-1"))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-3"))
                .andRespond(withSuccess("""
                        {"id":"subscription-1","eventType":"MEDIA_PUBLISHED","callbackUrl":"https://hooks.example.test/media","active":true,"createdAt":"2025-01-01T00:00:00Z"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://user-internal:8080/internal/v1/webhooks/subscription-1"))
                .andExpect(method(org.springframework.http.HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-3"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent());

        var webhook = client.getWebhook("subscription-1", "Bearer signed-session", "req-3");
        client.deleteWebhook("subscription-1", "Bearer signed-session", "req-3");

        assertEquals("MEDIA_PUBLISHED", webhook.eventType());
        server.verify();
    }

    @Test
    void routesWebhookCreateAndUpdateThroughThePrivateUserServiceAddress() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UserApiClient client = new UserApiClient(
                builder.build(), "http://gateway/api/user", "http://user-internal:8080");
        WebhookMutationRequest createRequest = new WebhookMutationRequest(
                "MEDIA_PUBLISHED", "https://hooks.example.test/assets");
        server.expect(requestTo("http://user-internal:8080/internal/v1/webhooks/register"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-4"))
                .andExpect(headerDoesNotExist("X-USER-ID"))
                .andExpect(content().json("""
                        {"eventType":"MEDIA_PUBLISHED","callbackUrl":"https://hooks.example.test/assets"}
                        """))
                .andRespond(withSuccess("""
                        {"id":"subscription-2","eventType":"MEDIA_PUBLISHED","secret":"whsec-once"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://user-internal:8080/internal/v1/webhooks/subscription-2"))
                .andExpect(method(org.springframework.http.HttpMethod.PUT))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-4"))
                .andRespond(withSuccess("""
                        {"id":"subscription-2","eventType":"LIVE_ENDED","callbackUrl":"https://hooks.example.test/live","active":true,"createdAt":"2025-01-01T00:00:00Z"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));

        var created = client.createWebhook(createRequest, "Bearer signed-session", "req-4");
        var updated = client.updateWebhook("subscription-2",
                new WebhookMutationRequest("LIVE_ENDED", "https://hooks.example.test/live"),
                "Bearer signed-session", "req-4");

        assertEquals("whsec-once", created.secret());
        assertEquals("https://hooks.example.test/assets", created.callbackUrl());
        assertEquals("LIVE_ENDED", updated.eventType());
        server.verify();
    }

    @Test
    void routesCredentialManagementThroughThePrivateUserServiceAddress() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        UserApiClient client = new UserApiClient(
                builder.build(), "http://gateway/api/user", "http://user-internal:8080");

        server.expect(requestTo("http://user-internal:8080/internal/v1/api-credentials"))
                .andExpect(method(org.springframework.http.HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-key"))
                .andRespond(withSuccess("""
                        [{"accessKey":"52c2bd2f-0c3a-4e3c-a8e9-5853f8e3baca","valid":true,"createdAt":null}]
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://user-internal:8080/internal/v1/api-credentials"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-key"))
                .andRespond(withSuccess("""
                        {"accessKey":"52c2bd2f-0c3a-4e3c-a8e9-5853f8e3baca","secretKey":"one-time-secret"}
                        """, org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://user-internal:8080/internal/v1/api-credentials/52c2bd2f-0c3a-4e3c-a8e9-5853f8e3baca"))
                .andExpect(method(org.springframework.http.HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer signed-session"))
                .andExpect(header("X-Request-ID", "req-key"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent());

        var listed = client.listApiCredentials("Bearer signed-session", "req-key");
        var created = client.createApiCredential("Bearer signed-session", "req-key");
        client.revokeApiCredential(java.util.UUID.fromString("52c2bd2f-0c3a-4e3c-a8e9-5853f8e3baca"),
                "Bearer signed-session", "req-key");

        assertEquals(1, listed.size());
        assertEquals("one-time-secret", created.secretKey());
        server.verify();
    }
}
