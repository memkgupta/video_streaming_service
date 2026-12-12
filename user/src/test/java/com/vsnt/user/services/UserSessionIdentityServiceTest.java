package com.vsnt.user.services;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserSessionIdentityServiceTest {
    private static final String SECRET = "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    private UserSessionIdentityService identityService;
    private SecretKey key;

    @BeforeEach
    void setUp() {
        key = Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(SECRET));
        identityService = new UserSessionIdentityService(SECRET);
    }

    @Test
    void verifiesSignatureIssuerAudienceAndExpirationBeforeReturningSubject() {
        assertEquals("admin-a", identityService.requireUserId("Bearer " + token(
                "admin-a", "vsnt-user", "vsnt-gateway", new Date(System.currentTimeMillis() + 60_000))));

        assertUnauthorized(null);
        assertUnauthorized("Bearer " + token("admin-a", "attacker", "vsnt-gateway", new Date(System.currentTimeMillis() + 60_000)));
        assertUnauthorized("Bearer " + token("admin-a", "vsnt-user", "wrong-audience", new Date(System.currentTimeMillis() + 60_000)));
        assertUnauthorized("Bearer " + token("admin-a", "vsnt-user", "vsnt-gateway", new Date(System.currentTimeMillis() - 60_000)));
        String tokenWithoutExpiration = Jwts.builder()
                .claim("token_use", "access")
                .subject("admin-a")
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new Date())
                .signWith(key)
                .compact();
        assertUnauthorized("Bearer " + tokenWithoutExpiration);
        assertUnauthorized("Bearer " + token("admin-a", "vsnt-user", "vsnt-gateway",
                new Date(System.currentTimeMillis() + 60_000), "refresh"));
    }

    private void assertUnauthorized(String header) {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> identityService.requireUserId(header));
        assertEquals(401, exception.getStatusCode().value());
    }

    private String token(String subject, String issuer, String audience, Date expiration) {
        return token(subject, issuer, audience, expiration, "access");
    }

    private String token(String subject, String issuer, String audience, Date expiration, String tokenUse) {
        return Jwts.builder()
                .claim("token_use", tokenUse)
                .subject(subject)
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(new Date())
                .expiration(expiration)
                .signWith(key)
                .compact();
    }
}
