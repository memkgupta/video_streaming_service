package com.vsnt.api_gateway.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminOrganizationContextFilterTest {
    private static final String SECRET = "test-admin-org-context-secret-key-0123456789";
    private static final String USER_ID = "user-1";
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    @Test
    void replacesCallerTenantHeadersWithGatewayResolvedAndSignedOrganizationContext() {
        WebClient webClient = userClient(HttpStatus.OK,
                "{\"id\":\"" + ORGANIZATION_ID + "\",\"name\":\"org\"}");
        AdminOrganizationContextFilter filter = new AdminOrganizationContextFilter(
                webClient, new AdminOrganizationContextSigner(SECRET));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/dashboard/quick-stats")
                        .header("Authorization", "Bearer session")
                        .header("X-USER-ID", USER_ID)
                        .header("X-Org-Id", "attacker-org")
                        .header("X-Org-User-Id", "attacker")
                        .header("X-Org-Signature", "caller-signature")
                        .build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertTrue(chain.invoked);
        assertEquals(ORGANIZATION_ID.toString(),
                chain.exchange.getRequest().getHeaders().getFirst("X-Org-Id"));
        assertEquals(USER_ID, chain.exchange.getRequest().getHeaders().getFirst("X-Org-User-Id"));
        assertFalse("caller-signature".equals(
                chain.exchange.getRequest().getHeaders().getFirst("X-Org-Signature")));
        String timestamp = chain.exchange.getRequest().getHeaders().getFirst("X-Org-Timestamp");
        assertEquals(new AdminOrganizationContextSigner(SECRET).sign(USER_ID,
                ORGANIZATION_ID.toString(), timestamp),
                chain.exchange.getRequest().getHeaders().getFirst("X-Org-Signature"));
    }

    @Test
    void rejectsUserWithoutAnOrganization() {
        AdminOrganizationContextFilter filter = new AdminOrganizationContextFilter(
                userClient(HttpStatus.NOT_FOUND, ""), new AdminOrganizationContextSigner(SECRET));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/dashboard/quick-stats")
                        .header("Authorization", "Bearer session")
                        .header("X-USER-ID", USER_ID)
                        .build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chain.invoked);
    }

    @Test
    void doesNotResolveOrganizationForOtherRoutes() {
        AdminOrganizationContextFilter filter = new AdminOrganizationContextFilter(
                WebClient.builder().exchangeFunction(request -> Mono.error(
                        new AssertionError("unexpected organization lookup"))).build(),
                new AdminOrganizationContextSigner(SECRET));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/admin/v1/organization").build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertTrue(chain.invoked);
    }

    private static WebClient userClient(HttpStatus status, String body) {
        return WebClient.builder().exchangeFunction(request -> Mono.just(
                ClientResponse.create(status)
                        .header("Content-Type", "application/json")
                        .body(body)
                        .build())).build();
    }

    private static final class CapturingChain implements WebFilterChain {
        private ServerWebExchange exchange;
        private boolean invoked;

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            this.exchange = exchange;
            this.invoked = true;
            return Mono.empty();
        }
    }
}
