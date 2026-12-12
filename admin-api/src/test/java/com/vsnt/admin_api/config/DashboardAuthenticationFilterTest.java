package com.vsnt.admin_api.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DashboardAuthenticationFilterTest {
    private static final String SECRET = "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    private DashboardAuthenticationFilter filter;
    private SecretKey key;

    @BeforeEach
    void setUp() {
        key = Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(SECRET));
        filter = new DashboardAuthenticationFilter(new JwtUserTokenVerifier(SECRET), new ObjectMapper());
    }

    @Test
    void rejectsMissingTokenEvenWhenCallerSuppliesIdentityHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/organization");
        request.addHeader("X-USER-ID", "victim");
        request.setAttribute(RequestIdFilter.ATTRIBUTE, "req-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertEquals("req-1", new ObjectMapper().readTree(response.getContentAsString()).get("requestId").asText());
        assertNull(chain.getRequest());
    }

    @Test
    void usesVerifiedTokenSubjectRatherThanCallerSuppliedIdentityHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/organization");
        request.addHeader("Authorization", "Bearer " + validToken("actual-user"));
        request.addHeader("X-USER-ID", "victim");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        MockHttpServletRequest forwarded = (MockHttpServletRequest) chain.getRequest();
        assertEquals("actual-user", forwarded.getAttribute(DashboardAuthenticationFilter.USER_ID_ATTRIBUTE));
        assertNotEquals(forwarded.getHeader("X-USER-ID"), forwarded.getAttribute(DashboardAuthenticationFilter.USER_ID_ATTRIBUTE));
        assertFalse(response.isCommitted());
    }

    @Test
    void playbackTelemetryUsesDeliveryCredentialInsteadOfDashboardSessionCredential() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/telemetry/playback");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertFalse(response.isCommitted());
        assertEquals(request, chain.getRequest());
    }

    private String validToken(String subject) {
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
}
