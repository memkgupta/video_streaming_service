package com.vsnt.asset_onboarding.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

@Service
public class JWTService {
    private static final String ISSUER = "vsnt-asset-onboarding";
    private static final String AUDIENCE = "vsnt-delivery";

    private final SecretKey secretKey;

    public JWTService(@Value("${app.security.jwt.delivery-secret}") String secret) {
        this.secretKey = loadKey(secret, "app.security.jwt.delivery-secret");
    }

    public String generateToken(String userId , String assetId, Long validity) {
        Map<String, Object> claims
                = new HashMap<>();
        claims.put("assetId", assetId);
        claims.put("userId", userId);
        return Jwts
                .builder()
                .claims()
                .add(claims)
                .subject(userId)
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis()+ validity))
                .and()
                .signWith(secretKey)
                .compact();
    }

    public String extractUserId(String token) {
        return extractClaims(token, Claims::getSubject);
    }
    public String extractAssetId(String token) {
        return extractClaims(token, (claims -> claims.get("assetId").toString()));
    }
    private <T> T extractClaims(String token, Function<Claims,T> claimResolver) {
        Claims claims = extractClaims(token);
        return claimResolver.apply(claims);
    }

    private Claims extractClaims(String token) {
        return Jwts
                .parser()
                .verifyWith(secretKey)
                .requireIssuer(ISSUER)
                .requireAudience(AUDIENCE)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isTokenValid(String token , String userId) {
        final String extracted = extractUserId(token);
        return (userId.equals(extracted) && !isTokenExpired(token));
    }

    public boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    private Date extractExpiration(String token) {
        return extractClaims(token, Claims::getExpiration);
    }

    private static SecretKey loadKey(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        try {
            System.out.println(value);
            byte[] decoded = Decoders.BASE64.decode(value.trim());
            return Keys.hmacShaKeyFor(decoded);
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException(propertyName + " is not a valid signing key", e);
        }
    }
}
