package com.vsnt.api_gateway.config.security;

import com.vsnt.api_gateway.config.RouteValidator;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ApiKeyAuthenticationFilterTest {

    private static final String SECURED_PATH = "/api/ai/v1/query";

    @Test
    void stripsClientSuppliedOrganizationWhenNoTrustedApiKeyWasValidated() {
        ApiKeyAuthenticationFilter filter = new ApiKeyAuthenticationFilter(
                WebClient.builder(), new RouteValidator(), "gateway-secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post(SECURED_PATH)
                        .header("X-Org-Id", "attacker-org")
                        .header("X-Gateway-Auth", "attacker-gateway-token")
                        .build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertNull(chain.exchange.getRequest().getHeaders().getFirst("X-Org-Id"));
    }

    @Test
    void overwritesClientSuppliedOrganizationWithValidatedApiKeyOrganization() {
        WebClient.Builder webClientBuilder = WebClient.builder().exchangeFunction(request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "application/json")
                        .body("{\"valid\":true,\"orgId\":\"trusted-org\",\"roles\":[]}")
                        .build()));
        ApiKeyAuthenticationFilter filter = new ApiKeyAuthenticationFilter(
                webClientBuilder, new RouteValidator(), "gateway-secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post(SECURED_PATH)
                        .header("X-Org-Id", "attacker-org")
                        .header("X-Gateway-Auth", "attacker-gateway-token")
                        .header("X-ACCESS-KEY", "key")
                        .header("X-ACCESS-SECRET", "secret")
                        .build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals("trusted-org", chain.exchange.getRequest().getHeaders().getFirst("X-Org-Id"));
        assertEquals("gateway-secret", chain.exchange.getRequest().getHeaders().getFirst("X-Gateway-Auth"));
    }

    @Test
    void rejectsCredentialsWhenUserServiceReturnsInvalidValidationResult() {
        WebClient.Builder webClientBuilder = WebClient.builder().exchangeFunction(request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "application/json")
                        .body("{\"valid\":false,\"roles\":[]}")
                        .build()));
        ApiKeyAuthenticationFilter filter = new ApiKeyAuthenticationFilter(
                webClientBuilder, new RouteValidator(), "gateway-secret");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post(SECURED_PATH)
                        .header("X-ACCESS-KEY", "key")
                        .header("X-ACCESS-SECRET", "invalid-secret")
                        .build());
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chain.wasCalled());
    }

    private static final class CapturingChain implements WebFilterChain {
        private ServerWebExchange exchange;

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            this.exchange = exchange;
            return Mono.empty();
        }

        private boolean wasCalled() {
            return exchange != null;
        }
    }
}
