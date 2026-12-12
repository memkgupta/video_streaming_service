package com.vsnt.admin_api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_USER_SECRET=dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==",
        "JWT_DELIVERY_SECRET=dGVzdC1kZWxpdmVyeS1zZWNyZXQta2V5LWZvci11bml0LXRlc3RzLTk4NzY1NDMyMTA=",
        "ADMIN_ORG_CONTEXT_SECRET=test-admin-org-context-secret-key-0123456789",
        "spring.flyway.enabled=false",
        "app.downstream.user-api-base-url=http://localhost:8001/api/user",
        "app.downstream.user-management-api-base-url=http://localhost:8080",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
class AdminApiApplicationTests {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void applicationStartsAndRejectsCallerSelectedIdentityWithoutBearerToken() throws Exception {
        mockMvc.perform(get("/v1/organization")
                        .header("X-USER-ID", "victim"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void dashboardQuickStatsRequiresGatewaySignedOrganizationContext() throws Exception {
        mockMvc.perform(get("/v1/dashboard/quick-stats")
                        .header("Authorization", "Bearer " + token("admin-a"))
                        .header("X-Org-Id", "00000000-0000-0000-0000-000000000001"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("organization_context_invalid"));
    }

    private static String token(String subject) {
        javax.crypto.SecretKey key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                java.util.Base64.getDecoder().decode(
                        "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ=="));
        return io.jsonwebtoken.Jwts.builder()
                .claim("token_use", "access")
                .subject(subject)
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new java.util.Date())
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }
}
