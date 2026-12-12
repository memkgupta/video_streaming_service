package com.vsnt.asset_onboarding.utils;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JWTServiceTest {

    private static final String SECRET =
            "dGVzdC1kZWxpdmVyeS1zZWNyZXQta2V5LWZvci11bml0LXRlc3RzLTk4NzY1NDMyMTA=";
    private static final String LEGACY_REPO_KEY =
            "RqxPOuVfHoBA8Uq40MhJvfY6qEHOOWWvg6N9W9vt23s=";

    private final JWTService service = new JWTService(SECRET);

    @Test
    void tokenSignedWithConfiguredSecretIsAccepted() {
        String token = service.generateToken("user-1", "42", 60_000L);

        assertEquals("user-1", service.extractUserId(token));
        assertEquals("42", service.extractAssetId(token));
        assertTrue(service.isTokenValid(token, "user-1"));
        assertFalse(service.isTokenExpired(token));
    }

    @Test
    void tokenSignedWithLegacyRepositoryKeyIsRejected() {
        String legacyToken = legacyToken();

        assertThrows(JwtException.class, () -> service.extractUserId(legacyToken));
    }

    @Test
    void blankSecretFailsFast() {
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> new JWTService("")
        );

        assertTrue(error.getMessage().contains("app.security.jwt.delivery-secret"));
        assertFalse(error.getMessage().contains(SECRET));
    }

    @Test
    void invalidBase64SecretFailsFast() {
        assertThrows(IllegalStateException.class, () -> new JWTService("not-base64!!"));
    }

    @Test
    void shortSecretFailsFast() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThrows(IllegalStateException.class, () -> new JWTService(shortKey));
    }

    private static String legacyToken() {
        return Jwts.builder()
                .claims()
                .add(Map.of("assetId", "42", "userId", "user-1"))
                .subject("user-1")
                .issuer("vsnt-asset-onboarding")
                .audience().add("vsnt-delivery").and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .and()
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(LEGACY_REPO_KEY)))
                .compact();
    }
}
