package com.vsnt.api_gateway.config.security;

import com.vsnt.api_gateway.config.RouteValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;


@Configuration
@EnableWebFluxSecurity
public class ApplicationSecurityConfig {
    @Bean
    public SecurityWebFilterChain springSecurityFilterChain(
            ServerHttpSecurity http,
            WebClient.Builder webClientBuilder,
            JWTFilter jwtFilter,
            AccessTokenFilter accessTokenFilter,
            AdminOrganizationContextSigner adminOrganizationContextSigner,
            RouteValidator routeValidator,
            @Value("${ai.gateway.shared-secret:}") String aiGatewaySecret
    ) {
        ApiKeyAuthenticationFilter apiKeyAuthenticationFilter = new ApiKeyAuthenticationFilter(
                webClientBuilder, routeValidator, aiGatewaySecret);
        AdminOrganizationContextFilter adminOrganizationContextFilter = new AdminOrganizationContextFilter(
                webClientBuilder.build(), adminOrganizationContextSigner);

        return http

                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(exchange -> {
                    exchange.matchers(s->{
                        System.out.println("Checking security for "+s.getRequest().getPath() + s.getRequest().getMethod());
                        if(!routeValidator.isSecured.test(s.getRequest()) || s.getRequest().getMethod().equals(HttpMethod.OPTIONS))
                        {
                            System.out.println("Pased security");
                            return ServerWebExchangeMatcher.MatchResult.match();

                        }
                        return ServerWebExchangeMatcher.MatchResult.notMatch();
                    }).permitAll().anyExchange().authenticated();
                }    )

                .addFilterAt(apiKeyAuthenticationFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .addFilterAfter(jwtFilter, SecurityWebFiltersOrder.AUTHENTICATION)
                .addFilterAfter(adminOrganizationContextFilter, SecurityWebFiltersOrder.AUTHORIZATION)

                .build();
    }

    @Bean
    public AdminOrganizationContextSigner adminOrganizationContextSigner(
            @Value("${app.security.admin-org-context-secret}") String secret) {
        return new AdminOrganizationContextSigner(secret);
    }

}
