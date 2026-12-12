package com.vsnt.user.services;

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
import java.util.Map;
import java.util.function.Function;

@Service
public class JWTService {
    private static final String ISSUER = "vsnt-user";
    private static final String AUDIENCE = "vsnt-gateway";
    private static final String TOKEN_USE_CLAIM = "token_use";
    private static final String ACCESS_TOKEN_USE = "access";
    private static final String REFRESH_TOKEN_USE = "refresh";
    private static final String EMAIL_VERIFIED_CLAIM = "email_verified";

    private final SecretKey secretKey;

    public JWTService(@Value("${app.security.jwt.user-secret}") String secret) {
        this.secretKey = loadKey(secret, "app.security.jwt.user-secret");
    }

    public String generateToken(String username) {
        return generateToken(username, ACCESS_TOKEN_USE, 10 * 60 * 1000L);
    }

    public String generateRefreshToken(String username) {
        return generateToken(username, REFRESH_TOKEN_USE, 24 * 60 * 60 * 1000L);
    }

    private String generateToken(String username, String tokenUse, long validityMillis) {
        Date now = new Date();
        Map<String, Object> claims = new java.util.HashMap<>();
        claims.put(TOKEN_USE_CLAIM, tokenUse);
        if (ACCESS_TOKEN_USE.equals(tokenUse)) {
            claims.put(EMAIL_VERIFIED_CLAIM, true);
        }
        return Jwts
                .builder()
                .claims()
                .add(claims)
                .subject(username)
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .issuedAt(now)
                .expiration(new Date(now.getTime() + validityMillis))
                .and()
                .signWith(secretKey)
                .compact();
    }

    public String extractUserName(String token) {
        return extractClaims(token, Claims::getSubject);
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

    public boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    public boolean isAccessToken(String token) {
        return ACCESS_TOKEN_USE.equals(extractClaims(token, claims -> claims.get(TOKEN_USE_CLAIM, String.class)));
    }

    public boolean isRefreshToken(String token) {
        return REFRESH_TOKEN_USE.equals(extractClaims(token, claims -> claims.get(TOKEN_USE_CLAIM, String.class)));
    }

    private Date extractExpiration(String token) {
        return extractClaims(token, Claims::getExpiration);
    }

    private static SecretKey loadKey(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        try {
            byte[] decoded = Decoders.BASE64.decode(value.trim());
            return Keys.hmacShaKeyFor(decoded);
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException(propertyName + " is not a valid signing key", e);
        }
    }
}
