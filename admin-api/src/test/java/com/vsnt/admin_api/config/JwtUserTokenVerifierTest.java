package com.vsnt.admin_api.config;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtUserTokenVerifierTest {
    private static final String SECRET = "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    private SecretKey signingKey;
    private JwtUserTokenVerifier verifier;

    @BeforeEach
    void setUp() {
        signingKey = Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(SECRET));
        verifier = new JwtUserTokenVerifier(SECRET);
    }

    @Test
    void acceptsValidUserTokenAndReturnsItsSubject() {
        String token = token("user-a", "vsnt-user", "vsnt-gateway", new Date(System.currentTimeMillis() + 60_000), signingKey);

        assertEquals("user-a", verifier.verifyAndGetSubject("Bearer " + token));
    }

    @Test
    void rejectsMissingAndMalformedAuthorizationHeaders() {
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject(null));
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("user-a"));
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer "));
    }

    @Test
    void rejectsExpiredWrongIssuerAndWrongAudienceTokens() {
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token("user-a", "vsnt-user", "vsnt-gateway",
                        new Date(System.currentTimeMillis() - 60_000), signingKey)));
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token("user-a", "other-issuer", "vsnt-gateway",
                        new Date(System.currentTimeMillis() + 60_000), signingKey)));
        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token("user-a", "vsnt-user", "other-audience",
                        new Date(System.currentTimeMillis() + 60_000), signingKey)));
    }

    @Test
    void rejectsTokensWithoutAnExpirationClaim() {
        String token = Jwts.builder()
                .claim("token_use", "access")
                .subject("user-a")
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new Date())
                .signWith(signingKey)
                .compact();

        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token));
    }

    @Test
    void rejectsRefreshTokensAtTheDashboardBoundary() {
        String token = Jwts.builder()
                .claim("token_use", "refresh")
                .subject("user-a")
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signingKey)
                .compact();

        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token));
    }

    @Test
    void rejectsTokensSignedByAnotherKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor("not-the-configured-signing-key-123456".getBytes(StandardCharsets.UTF_8));
        String token = token("user-a", "vsnt-user", "vsnt-gateway", new Date(System.currentTimeMillis() + 60_000), otherKey);

        assertThrows(JwtUserTokenVerifier.InvalidUserTokenException.class,
                () -> verifier.verifyAndGetSubject("Bearer " + token));
    }

    private static String token(String subject, String issuer, String audience, Date expiration, SecretKey key) {
        return Jwts.builder()
                .claim("token_use", "access")
                .subject(subject)
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(new Date())
                .expiration(expiration)
                .signWith(key)
                .compact();
    }
}
