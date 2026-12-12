package com.vsnt.api_gateway.config.security;

import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.Duration;
import java.util.UUID;

/** Resolves tenant context from the authenticated session for dashboard quick stats. */
public final class AdminOrganizationContextFilter implements WebFilter {
    public static final String ORGANIZATION_HEADER = "X-Org-Id";
    public static final String USER_HEADER = "X-Org-User-Id";
    public static final String TIMESTAMP_HEADER = "X-Org-Timestamp";
    public static final String SIGNATURE_HEADER = "X-Org-Signature";

    private static final String USER_ID_HEADER = "X-USER-ID";
    private static final String USER_ORGANIZATION_URI = "lb://user/v1/organisation/me";
    private static final String DASHBOARD_STATS_PATH = "/api/admin/v1/dashboard/quick-stats";

    private final WebClient webClient;
    private final AdminOrganizationContextSigner signer;

    public AdminOrganizationContextFilter(WebClient webClient, AdminOrganizationContextSigner signer) {
        this.webClient = webClient;
        this.signer = signer;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!"GET".equals(exchange.getRequest().getMethod().name())
                || !DASHBOARD_STATS_PATH.equals(exchange.getRequest().getPath().value())) {
            return chain.filter(exchange);
        }

        String authorization = exchange.getRequest().getHeaders().getFirst("Authorization");
        String userId = exchange.getRequest().getHeaders().getFirst(USER_ID_HEADER);
        if (authorization == null || userId == null || userId.isBlank()) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        return webClient.get()
                .uri(USER_ORGANIZATION_URI)
                .header("Authorization", authorization)
                .retrieve()
                .bodyToMono(UserOrganization.class)
                .timeout(Duration.ofSeconds(5))
                .map(organization -> new OrganizationLookup(organization, null))
                .onErrorResume(error -> {
                    HttpStatus status = error instanceof WebClientResponseException responseException
                            ? mapStatus(responseException.getStatusCode().value())
                            : HttpStatus.SERVICE_UNAVAILABLE;
                    return Mono.just(new OrganizationLookup(null, status));
                })
                .defaultIfEmpty(new OrganizationLookup(null, HttpStatus.FORBIDDEN))
                .flatMap(lookup -> {
                    if (lookup.failureStatus() != null) {
                        return reject(exchange, lookup.failureStatus());
                    }
                    UserOrganization organization = lookup.organization();
                    if (organization == null || organization.id() == null) {
                        return reject(exchange, HttpStatus.FORBIDDEN);
                    }

                    String organizationId = organization.id().toString();
                    String timestamp = Long.toString(Instant.now().getEpochSecond());
                    String signature = signer.sign(userId, organizationId, timestamp);
                    var request = exchange.getRequest().mutate()
                            .headers(headers -> {
                                // Replace, never append to or trust caller-provided tenant context.
                                headers.set(ORGANIZATION_HEADER, organizationId);
                                headers.set(USER_HEADER, userId);
                                headers.set(TIMESTAMP_HEADER, timestamp);
                                headers.set(SIGNATURE_HEADER, signature);
                            })
                            .build();
                    return chain.filter(exchange.mutate().request(request).build());
                });
    }

    private static Mono<Void> reject(ServerWebExchange exchange, HttpStatus status) {
        exchange.getResponse().setStatusCode(status);
        return exchange.getResponse().setComplete();
    }

    private static HttpStatus mapStatus(int status) {
        if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.FORBIDDEN.value()) {
            return HttpStatus.FORBIDDEN;
        }
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            return HttpStatus.UNAUTHORIZED;
        }
        return HttpStatus.SERVICE_UNAVAILABLE;
    }

    private record UserOrganization(UUID id, String name) { }
    private record OrganizationLookup(UserOrganization organization, HttpStatus failureStatus) { }
}
