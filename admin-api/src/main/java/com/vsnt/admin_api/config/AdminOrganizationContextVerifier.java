package com.vsnt.admin_api.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Verifies gateway-signed tenant context before it is used for dashboard queries. */
@Component
public class AdminOrganizationContextVerifier {
    private static final String ALGORITHM = "HmacSHA256";
    private static final String METHOD = "GET";
    private static final String PATH = "/v1/dashboard/quick-stats";
    private static final long MAX_AGE_SECONDS = 60;

    private final SecretKey key;

    public AdminOrganizationContextVerifier(
            @Value("${app.security.admin-org-context-secret}") String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("ADMIN_ORG_CONTEXT_SECRET must contain at least 32 bytes");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String verifyAndGetOrganizationId(String authenticatedUserId,
                                             String forwardedUserId,
                                             String organizationId,
                                             String timestamp,
                                             String signature) {
        if (authenticatedUserId == null || !authenticatedUserId.equals(forwardedUserId)
                || organizationId == null || timestamp == null || signature == null) {
            throw new InvalidOrganizationContextException();
        }

        final UUID parsedOrganizationId;
        final long issuedAt;
        final byte[] providedSignature;
        try {
            parsedOrganizationId = UUID.fromString(organizationId);
            issuedAt = Long.parseLong(timestamp);
            providedSignature = Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            throw new InvalidOrganizationContextException();
        }

        long now = Instant.now().getEpochSecond();
        if (issuedAt < now - MAX_AGE_SECONDS || issuedAt > now + MAX_AGE_SECONDS) {
            throw new InvalidOrganizationContextException();
        }

        byte[] expectedSignature = sign(authenticatedUserId, parsedOrganizationId.toString(), timestamp);
        if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
            throw new InvalidOrganizationContextException();
        }
        return parsedOrganizationId.toString();
    }

    private byte[] sign(String userId, String organizationId, String timestamp) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            String canonical = "v1\n" + METHOD + "\n" + PATH + "\n" + userId + "\n"
                    + organizationId + "\n" + timestamp;
            return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("Unable to verify dashboard organization context", e);
        }
    }

    public static final class InvalidOrganizationContextException extends RuntimeException {
        public InvalidOrganizationContextException() {
            super("A trusted organization context is required");
        }
    }
}
