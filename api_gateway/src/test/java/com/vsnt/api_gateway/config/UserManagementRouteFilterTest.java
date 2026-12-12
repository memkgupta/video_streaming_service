package com.vsnt.api_gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserManagementRouteFilterTest {
    private final UserManagementRouteFilter filter = new UserManagementRouteFilter();

    @Test
    void hidesUserServiceManagementRoutes() {
        for (String path : new String[] {
                "/api/user/v1/webhooks/subscription-1",
                "/api/user/v1/webhooks%2Fregister",
                "/api/user/v1/%77ebhooks/register",
                "/api/user/v1/organisation/api-key",
                "/api/user/v1/organisation/api-key/6cb77188-e1b4-4e36-ae21-94766a8f4ecf",
                "/api/user/internal/v1/api-credentials",
                "/api/user/internal/v1/webhooks/register",
                "/api/user/internal/v1/%61pi-credentials"
        }) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.delete(path).build());
            CapturingChain chain = new CapturingChain();

            filter.filter(exchange, chain).block();

            assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode());
            assertFalse(chain.invoked);
        }
    }

    @Test
    void leavesAdminWebhookRoutesAndOtherUserRoutesAvailable() {
        MockServerWebExchange adminExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/webhooks").build());
        CapturingChain adminChain = new CapturingChain();

        filter.filter(adminExchange, adminChain).block();

        assertTrue(adminChain.invoked);
        assertNull(adminExchange.getResponse().getStatusCode());

        MockServerWebExchange userExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/user/v1/organisation/me").build());
        CapturingChain userChain = new CapturingChain();

        filter.filter(userExchange, userChain).block();

        assertTrue(userChain.invoked);
        assertNull(userExchange.getResponse().getStatusCode());

        MockServerWebExchange validationExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/user/v1/authorise/validate-key").build());
        CapturingChain validationChain = new CapturingChain();

        filter.filter(validationExchange, validationChain).block();

        assertTrue(validationChain.invoked);
        assertNull(validationExchange.getResponse().getStatusCode());

        MockServerWebExchange webhookLookupExchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/user/v1/authorise/webhook-subscriptions")
                        .queryParam("orgId", "org-1")
                        .queryParam("eventType", "MEDIA_PUBLISHED")
                        .build());
        CapturingChain webhookLookupChain = new CapturingChain();

        filter.filter(webhookLookupExchange, webhookLookupChain).block();

        assertTrue(webhookLookupChain.invoked);
        assertNull(webhookLookupExchange.getResponse().getStatusCode());
    }

    private static final class CapturingChain implements WebFilterChain {
        private boolean invoked;

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            invoked = true;
            return Mono.empty();
        }
    }
}
