package com.vsnt.api_gateway.config.security;

import com.vsnt.api_gateway.config.RouteValidator;
import com.vsnt.api_gateway.utils.DeliveryJWTService;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.ArrayList;

@Component
public class AccessTokenFilter implements WebFilter {
    private static final Logger log = LoggerFactory.getLogger(AccessTokenFilter.class);

    private final DeliveryJWTService deliveryJWTService;
    private final RouteValidator routeValidator;

    public AccessTokenFilter(DeliveryJWTService deliveryJWTService, RouteValidator routeValidator) {
        this.deliveryJWTService = deliveryJWTService;
        this.routeValidator = routeValidator;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!routeValidator.isSecured.test(exchange.getRequest())) {
            return chain.filter(exchange);
        }

        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .flatMap(authentication -> {
                    if (authentication != null && authentication.isAuthenticated()) {
                        return chain.filter(exchange);
                    }
                    return processAccessToken(exchange, chain);
                })
                .switchIfEmpty(Mono.defer(() -> processAccessToken(exchange, chain)));
    }

    private Mono<Void> processAccessToken(ServerWebExchange exchange, WebFilterChain chain) {
        String raw = exchange.getRequest().getHeaders().getFirst("X-ACCESS-TOKEN");

        // No token — pass through, let other filters or security handle it
        if (raw == null || raw.isEmpty()) {
            return chain.filter(exchange);
        }



        String token = raw;

        try {
            if (deliveryJWTService.isTokenExpired(token)) {
                exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                return exchange.getResponse().setComplete();
            }

            String assetId = deliveryJWTService.extractClaims(token, claims -> claims.get("assetId", String.class));
            String userId = deliveryJWTService.extractClaims(token, Claims::getSubject);

            ServerHttpRequest mutatedRequest = exchange.getRequest()
                    .mutate()
                    .header("X-ASSET-ID", assetId)
                    .header("X-USER-ID", userId)
                    .build();

            ServerWebExchange mutatedExchange = exchange.mutate()
                    .request(mutatedRequest)
                    .build();

            Authentication auth = new PreAuthenticatedAuthenticationToken(
                    assetId, null, new ArrayList<>()
            );

            return chain.filter(mutatedExchange)
                    .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth));
        } catch (Exception e) {
            log.warn("Access token validation failed", e);

            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }
    }
}
