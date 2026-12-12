package com.vsnt.api_gateway.utils;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import java.util.Date;
import java.util.Map;

/**
 * Shared token builders for gateway JWT tests. These secrets are test-only.
 */
public final class JwtTestTokens {

    public static final String USER_SECRET =
            "dGVzdC11c2VyLXNlY3JldC1rZXktZm9yLXVuaXQtdGVzdHMtMDEyMzQ1Njc4OQ==";
    public static final String DELIVERY_SECRET =
            "dGVzdC1kZWxpdmVyeS1zZWNyZXQta2V5LWZvci11bml0LXRlc3RzLTk4NzY1NDMyMTA=";
    public static final String LEGACY_REPO_KEY =
            "RqxPOuVfHoBA8Uq40MhJvfY6qEHOOWWvg6N9W9vt23s=";

    public static final String USER_ISSUER = "vsnt-user";
    public static final String USER_AUDIENCE = "vsnt-gateway";
    public static final String DELIVERY_ISSUER = "vsnt-asset-onboarding";
    public static final String DELIVERY_AUDIENCE = "vsnt-delivery";

    private JwtTestTokens() {
    }

    public static String userToken(String signingKeyBase64) {
        return token(signingKeyBase64, USER_ISSUER, USER_AUDIENCE,
                Map.of("token_use", "access", "email_verified", true));
    }

    public static String deliveryToken(String signingKeyBase64) {
        return token(
                signingKeyBase64,
                DELIVERY_ISSUER,
                DELIVERY_AUDIENCE,
                Map.of("assetId", "42", "userId", "user-1")
        );
    }

    public static String token(
            String signingKeyBase64,
            String issuer,
            String audience,
            Map<String, Object> claims
    ) {
        return Jwts.builder()
                .claims()
                .add(claims)
                .subject("user-1")
                .issuer(issuer)
                .audience().add(audience).and()
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .and()
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(signingKeyBase64)))
                .compact();
    }
}
