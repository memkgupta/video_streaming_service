package com.vsnt.api_gateway.config;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UserManagementRouteFilter implements WebFilter {
    private static final List<String> USER_MANAGEMENT_PATHS = List.of(
            "/api/user/v1/webhooks",
            "/api/user/internal/v1/webhooks",
            "/api/user/v1/organisation/api-key",
            "/api/user/internal/v1/api-credentials");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String rawPath = exchange.getRequest().getURI().getRawPath();
        if (isUserManagementPath(rawPath)) {
            exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
            return exchange.getResponse().setComplete();
        }
        return chain.filter(exchange);
    }

    private static boolean isUserManagementPath(String rawPath) {
        String path = rawPath;
        // Decode multiple layers so percent-encoded path variants cannot bypass the block.
        for (int decodeCount = 0; decodeCount < 3; decodeCount++) {
            if (matchesBlockedManagementPath(path)) {
                return true;
            }
            String decodedPath;
            try {
                decodedPath = UriUtils.decode(path, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ignored) {
                return false;
            }
            if (decodedPath.equals(path)) {
                return false;
            }
            path = decodedPath;
        }
        return matchesBlockedManagementPath(path);
    }

    private static boolean matchesBlockedManagementPath(String path) {
        return USER_MANAGEMENT_PATHS.stream()
                .anyMatch(base -> path.equals(base) || path.startsWith(base + "/"));
    }
}
