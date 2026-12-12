package com.vsnt.admin_api.dashboard;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.WeakKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;

@Component
public class PlaybackDeliveryTokenVerifier {
    private static final String ISSUER = "vsnt-asset-onboarding";
    private static final String AUDIENCE = "vsnt-delivery";
    private final SecretKey key;

    public PlaybackDeliveryTokenVerifier(@Value("${app.security.jwt.delivery-secret}") String secret) {
        try {
            this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret.trim()));
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException("app.security.jwt.delivery-secret is not a valid signing key", e);
        }
    }

    public String verifyAndGetAssetId(String token) {
        if (token == null || token.isBlank()) throw new InvalidDeliveryTokenException();
        try {
            Claims claims = Jwts.parser().verifyWith(key).requireIssuer(ISSUER).requireAudience(AUDIENCE)
                    .build().parseSignedClaims(token).getPayload();
            String assetId = claims.get("assetId", String.class);
            if (assetId == null || assetId.isBlank()) throw new InvalidDeliveryTokenException();
            Long.parseLong(assetId);
            return assetId;
        } catch (InvalidDeliveryTokenException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidDeliveryTokenException();
        }
    }

    public static final class InvalidDeliveryTokenException extends RuntimeException { }
}
