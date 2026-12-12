package com.vsnt.api_gateway.utils;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeliveryJWTServiceTest {

    private final DeliveryJWTService service =
            new DeliveryJWTService(JwtTestTokens.DELIVERY_SECRET);

    @Test
    void deliveryTokenSignedWithConfiguredSecretIsAccepted() {
        String token = JwtTestTokens.deliveryToken(JwtTestTokens.DELIVERY_SECRET);

        assertEquals("42", service.extractAssetId(token));
        assertEquals("user-1", service.extractUserId(token));
        assertFalse(service.isTokenExpired(token));
    }

    @Test
    void tokenSignedWithLegacyRepositoryKeyIsRejected() {
        String legacyToken = JwtTestTokens.deliveryToken(JwtTestTokens.LEGACY_REPO_KEY);

        assertThrows(JwtException.class, () -> service.extractAssetId(legacyToken));
    }

    @Test
    void deliveryTokenSignedWithUserSecretIsRejected() {
        String wrongKeyToken = JwtTestTokens.deliveryToken(JwtTestTokens.USER_SECRET);

        assertThrows(JwtException.class, () -> service.extractAssetId(wrongKeyToken));
    }

    @Test
    void userFamilyTokenIsRejectedEvenWithDeliveryKey() {
        String userToken = JwtTestTokens.userToken(JwtTestTokens.DELIVERY_SECRET);

        assertThrows(JwtException.class, () -> service.extractAssetId(userToken));
    }

    @Test
    void wrongAudienceIsRejected() {
        String token = JwtTestTokens.token(
                JwtTestTokens.DELIVERY_SECRET,
                JwtTestTokens.DELIVERY_ISSUER,
                "some-other-service",
                java.util.Map.of("assetId", "42")
        );

        assertThrows(JwtException.class, () -> service.extractAssetId(token));
    }

    @Test
    void blankSecretFailsFast() {
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> new DeliveryJWTService("")
        );

        assertTrue(error.getMessage().contains("app.security.jwt.delivery-secret"));
        assertFalse(error.getMessage().contains(JwtTestTokens.DELIVERY_SECRET));
    }

    @Test
    void invalidBase64SecretFailsFast() {
        assertThrows(IllegalStateException.class, () -> new DeliveryJWTService("not-base64!!"));
    }

    @Test
    void shortSecretFailsFast() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThrows(IllegalStateException.class, () -> new DeliveryJWTService(shortKey));
    }
}
