package com.vsnt.api_gateway.utils;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JWTServiceTest {

    private final JWTService service = new JWTService(JwtTestTokens.USER_SECRET);

    @Test
    void userTokenSignedWithConfiguredSecretIsAccepted() {
        String token = JwtTestTokens.userToken(JwtTestTokens.USER_SECRET);

        assertEquals("user-1", service.extractUserName(token));
        assertFalse(service.isTokenExpired(token));
    }

    @Test
    void refreshTokenCannotAuthenticateAsAUserAccessToken() {
        String refreshToken = JwtTestTokens.token(
                JwtTestTokens.USER_SECRET,
                JwtTestTokens.USER_ISSUER,
                JwtTestTokens.USER_AUDIENCE,
                java.util.Map.of("token_use", "refresh"));

        assertThrows(RuntimeException.class, () -> service.validate(refreshToken).block());
    }

    @Test
    void unverifiedUserTokenCannotAuthenticate() {
        String token = JwtTestTokens.token(
                JwtTestTokens.USER_SECRET,
                JwtTestTokens.USER_ISSUER,
                JwtTestTokens.USER_AUDIENCE,
                java.util.Map.of("token_use", "access", "email_verified", false));

        assertThrows(RuntimeException.class, () -> service.validate(token).block());
    }

    @Test
    void legacyUserTokenWithoutVerificationClaimCannotAuthenticate() {
        String token = JwtTestTokens.token(
                JwtTestTokens.USER_SECRET,
                JwtTestTokens.USER_ISSUER,
                JwtTestTokens.USER_AUDIENCE,
                java.util.Map.of("token_use", "access"));

        assertThrows(RuntimeException.class, () -> service.validate(token).block());
    }

    @Test
    void tokenSignedWithLegacyRepositoryKeyIsRejected() {
        String legacyToken = JwtTestTokens.userToken(JwtTestTokens.LEGACY_REPO_KEY);

        assertThrows(JwtException.class, () -> service.extractUserName(legacyToken));
    }

    @Test
    void userTokenSignedWithDeliverySecretIsRejected() {
        String wrongKeyToken = JwtTestTokens.userToken(JwtTestTokens.DELIVERY_SECRET);

        assertThrows(JwtException.class, () -> service.extractUserName(wrongKeyToken));
    }

    @Test
    void deliveryFamilyTokenIsRejectedEvenWithUserKey() {
        String deliveryToken = JwtTestTokens.deliveryToken(JwtTestTokens.USER_SECRET);

        assertThrows(JwtException.class, () -> service.extractUserName(deliveryToken));
    }

    @Test
    void blankSecretFailsFast() {
        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> new JWTService(" ")
        );

        assertTrue(error.getMessage().contains("app.security.jwt.user-secret"));
        assertFalse(error.getMessage().contains(JwtTestTokens.USER_SECRET));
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
}
