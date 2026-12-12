package com.vsnt.user.services;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JWTServiceTest {

    private static final String SECRET =
            "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    private static final String LEGACY_REPO_KEY =
            "RqxPOuVfHoBA8Uq40MhJvfY6qEHOOWWvg6N9W9vt23s=";

    private final JWTService service = new JWTService(SECRET);

    @Test
    void tokenSignedWithConfiguredSecretIsAccepted() {
        String token = service.generateToken("user-1");

        assertEquals("user-1", service.extractUserName(token));
        assertFalse(service.isTokenExpired(token));
        assertTrue(service.isAccessToken(token));
        assertFalse(service.isRefreshToken(token));
    }

    @Test
    void refreshTokenIsDistinctAndCannotBeUsedAsAnAccessToken() {
        String token = service.generateRefreshToken("user-1");

        assertTrue(service.isRefreshToken(token));
        assertFalse(service.isAccessToken(token));
    }

    @Test
    void tokenSignedWithLegacyRepositoryKeyIsRejected() {
        String legacyToken = legacyToken();

        assertThrows(JwtException.class, () -> service.extractUserName(legacyToken));
    }

    @Test
    void blankSecretFailsFast() {
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> new JWTService(" ")
        );

        assertTrue(error.getMessage().contains("app.security.jwt.user-secret"));
        assertFalse(error.getMessage().contains(SECRET));
    }

    @Test
    void invalidBase64SecretFailsFast() {
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> new JWTService("not-base64!!")
        );

        assertTrue(error.getMessage().contains("app.security.jwt.user-secret"));
    }

    @Test
    void shortSecretFailsFast() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThrows(IllegalStateException.class, () -> new JWTService(shortKey));
    }

    private static String legacyToken() {
        return Jwts.builder()
                .claims()
                .subject("user-1")
                .issuer("vsnt-user")
                .audience().add("vsnt-gateway").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .and()
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(LEGACY_REPO_KEY)))
                .compact();
    }
}
