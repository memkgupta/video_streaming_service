package com.vsnt.admin_api.dashboard;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlaybackDeliveryTokenVerifierTest {
    private static final String SECRET = "dGVzdC1kZWxpdmVyeS1zZWNyZXQta2V5LWZvci11bml0LXRlc3RzLTk4NzY1NDMyMTA=";
    private PlaybackDeliveryTokenVerifier verifier;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        signingKey = Keys.hmacShaKeyFor(java.util.Base64.getDecoder().decode(SECRET));
        verifier = new PlaybackDeliveryTokenVerifier(SECRET);
    }

    @Test
    void returnsAssetIdOnlyFromAValidDeliveryToken() {
        assertEquals("42", verifier.verifyAndGetAssetId(token("42", "vsnt-asset-onboarding", "vsnt-delivery",
                new Date(System.currentTimeMillis() + 60_000), signingKey)));
    }

    @Test
    void rejectsMissingMalformedExpiredWrongAudienceAndNonNumericAssetIds() {
        assertThrows(PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException.class,
                () -> verifier.verifyAndGetAssetId(null));
        assertThrows(PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException.class,
                () -> verifier.verifyAndGetAssetId("not-a-jwt"));
        assertThrows(PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException.class,
                () -> verifier.verifyAndGetAssetId(token("42", "vsnt-asset-onboarding", "other",
                        new Date(System.currentTimeMillis() + 60_000), signingKey)));
        assertThrows(PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException.class,
                () -> verifier.verifyAndGetAssetId(token("42", "vsnt-asset-onboarding", "vsnt-delivery",
                        new Date(System.currentTimeMillis() - 60_000), signingKey)));
        assertThrows(PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException.class,
                () -> verifier.verifyAndGetAssetId(token("not-numeric", "vsnt-asset-onboarding", "vsnt-delivery",
                        new Date(System.currentTimeMillis() + 60_000), signingKey)));
    }

    private static String token(String assetId, String issuer, String audience, Date expiration, SecretKey key) {
        return Jwts.builder().claim("assetId", assetId).subject("viewer")
                .issuer(issuer).audience().add(audience).and()
                .issuedAt(new Date()).expiration(expiration).signWith(key).compact();
    }
}
