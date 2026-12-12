package com.vsnt.api_gateway.config.security;

import com.vsnt.api_gateway.config.RouteValidator;
import com.vsnt.api_gateway.utils.DeliveryJWTService;
import com.vsnt.api_gateway.utils.JWTService;
import com.vsnt.api_gateway.utils.JwtTestTokens;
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

class JWTFilterTest {

    private static final String SECURED_PATH = "/api/asset_onboarding/v1/watch/abc";

    private final JWTFilter filter = new JWTFilter(
            new JWTService(JwtTestTokens.USER_SECRET),
            new DeliveryJWTService(JwtTestTokens.DELIVERY_SECRET),
            new RouteValidator()
    );

    @Test
    void accessTokenSignedWithLegacyKeyIsRejected() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(SECURED_PATH)
                        .header("X-ACCESS-TOKEN",
                                JwtTestTokens.deliveryToken(JwtTestTokens.LEGACY_REPO_KEY))
                        .build()
        );
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chain.invoked);
    }

    @Test
    void validDeliveryTokenInjectsVerifiedAssetHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(SECURED_PATH)
                        .header("X-ACCESS-TOKEN",
                                JwtTestTokens.deliveryToken(JwtTestTokens.DELIVERY_SECRET))
                        .build()
        );
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertNull(exchange.getResponse().getStatusCode());
        assertTrue(chain.invoked);
        assertEquals("42", chain.exchange.getRequest().getHeaders().getFirst("X-ASSET-ID"));
        assertEquals("user-1", chain.exchange.getRequest().getHeaders().getFirst("X-USER-ID"));
    }

    @Test
    void userTokenSignedWithLegacyKeyIsRejected() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(SECURED_PATH)
                        .header("Authorization",
                                "Bearer " + JwtTestTokens.userToken(JwtTestTokens.LEGACY_REPO_KEY))
                        .build()
        );
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chain.invoked);
    }

    @Test
    void validUserTokenInjectsVerifiedUserHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(SECURED_PATH)
                        .header("Authorization",
                                "Bearer " + JwtTestTokens.userToken(JwtTestTokens.USER_SECRET))
                        .build()
        );
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertNull(exchange.getResponse().getStatusCode());
        assertTrue(chain.invoked);
        assertEquals("user-1", chain.exchange.getRequest().getHeaders().getFirst("X-USER-ID"));
    }

    @Test
    void refreshTokenCannotAuthenticateAsAUserSession() {
        String refreshToken = JwtTestTokens.token(
                JwtTestTokens.USER_SECRET,
                JwtTestTokens.USER_ISSUER,
                JwtTestTokens.USER_AUDIENCE,
                java.util.Map.of("token_use", "refresh"));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(SECURED_PATH)
                        .header("Authorization", "Bearer " + refreshToken)
                        .build()
        );
        CapturingChain chain = new CapturingChain();

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chain.invoked);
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
