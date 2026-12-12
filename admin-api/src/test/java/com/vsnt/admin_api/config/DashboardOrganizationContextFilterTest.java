package com.vsnt.admin_api.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DashboardOrganizationContextFilterTest {
    private static final String JWT_SECRET = "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    private static final String ORG_SECRET = "test-admin-org-context-secret-key-0123456789";
    private static final String USER_ID = "admin-a";
    private static final String ORGANIZATION_ID = UUID.randomUUID().toString();

    @Test
    void acceptsOnlyFreshGatewaySignatureBoundToAuthenticatedUser() throws Exception {
        long timestamp = System.currentTimeMillis() / 1000;
        MockHttpServletRequest request = request(USER_ID, ORGANIZATION_ID, timestamp,
                signature(USER_ID, ORGANIZATION_ID, timestamp));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter().doFilter(request, response, chain);

        assertEquals(ORGANIZATION_ID, ((MockHttpServletRequest) chain.getRequest())
                .getAttribute(DashboardOrganizationContextFilter.ORGANIZATION_ID_ATTRIBUTE));
        assertEquals(200, response.getStatus());
    }

    @Test
    void rejectsClientForgedOrUserMismatchedOrganizationContext() throws Exception {
        long timestamp = System.currentTimeMillis() / 1000;
        MockHttpServletRequest request = request("different-user", ORGANIZATION_ID, timestamp,
                signature("different-user", ORGANIZATION_ID, timestamp));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter().doFilter(request, response, chain);

        assertEquals(403, response.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void rejectsExpiredOrganizationContext() throws Exception {
        long timestamp = System.currentTimeMillis() / 1000 - 120;
        MockHttpServletRequest request = request(USER_ID, ORGANIZATION_ID, timestamp,
                signature(USER_ID, ORGANIZATION_ID, timestamp));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter().doFilter(request, response, chain);

        assertEquals(403, response.getStatus());
        assertNull(chain.getRequest());
    }

    private static DashboardOrganizationContextFilter filter() {
        return new DashboardOrganizationContextFilter(
                new AdminOrganizationContextVerifier(ORG_SECRET), new ObjectMapper());
    }

    private static MockHttpServletRequest request(String forwardedUserId,
                                                  String organizationId,
                                                  long timestamp,
                                                  String signature) {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "GET", "/v1/dashboard/quick-stats");
        request.addHeader("Authorization", "Bearer " + userToken(USER_ID));
        request.addHeader("X-Org-User-Id", forwardedUserId);
        request.addHeader("X-Org-Id", organizationId);
        request.addHeader("X-Org-Timestamp", Long.toString(timestamp));
        request.addHeader("X-Org-Signature", signature);
        request.setAttribute(DashboardAuthenticationFilter.USER_ID_ATTRIBUTE, USER_ID);
        return request;
    }

    private static String userToken(String subject) {
        SecretKey key = Keys.hmacShaKeyFor(Base64.getDecoder().decode(JWT_SECRET));
        return Jwts.builder()
                .claim("token_use", "access")
                .subject(subject)
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }

    private static String signature(String userId, String organizationId, long timestamp) throws Exception {
        SecretKey key = new SecretKeySpec(ORG_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(key);
        String canonical = "v1\nGET\n/v1/dashboard/quick-stats\n" + userId + "\n"
                + organizationId + "\n" + timestamp;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
    }
}
