package com.vsnt.api_gateway.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.function.Function;

/**
 * Verifies asset delivery tokens issued by asset-onboarding (X-ACCESS-TOKEN).
 * User session tokens are verified by {@link JWTService} with a different key.
 */
@Service
public class DeliveryJWTService {
    private static final String ISSUER = "vsnt-asset-onboarding";
    private static final String AUDIENCE = "vsnt-delivery";

    private final SecretKey secretKey;

    public DeliveryJWTService(@Value("${app.security.jwt.delivery-secret}") String secret) {
        this.secretKey = JwtKeyLoader.load(secret, "app.security.jwt.delivery-secret");
    }

    public <T> T extractClaims(String token, Function<Claims,T> claimResolver) {
        return claimResolver.apply(extractClaims(token));
    }

    public String extractAssetId(String token) {
        return extractClaims(token, claims -> claims.get("assetId", String.class));
    }

    public String extractUserId(String token) {
        return extractClaims(token, Claims::getSubject);
    }

    public boolean isTokenExpired(String token) {
        return extractClaims(token, Claims::getExpiration).before(new Date());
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
}
