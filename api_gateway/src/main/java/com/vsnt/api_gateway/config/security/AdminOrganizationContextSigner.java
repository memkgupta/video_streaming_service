package com.vsnt.api_gateway.config.security;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Signs the organization context that the gateway resolved for dashboard quick stats. */
public final class AdminOrganizationContextSigner {
    private static final String ALGORITHM = "HmacSHA256";
    private static final String METHOD = "GET";
    private static final String PATH = "/v1/dashboard/quick-stats";

    private final SecretKey key;

    public AdminOrganizationContextSigner(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("ADMIN_ORG_CONTEXT_SECRET must contain at least 32 bytes");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String sign(String userId, String organizationId, String timestamp) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] signature = mac.doFinal(canonical(userId, organizationId, timestamp)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to sign dashboard organization context", e);
        }
    }

    private static String canonical(String userId, String organizationId, String timestamp) {
        return "v1\n" + METHOD + "\n" + PATH + "\n" + userId + "\n" + organizationId + "\n" + timestamp;
    }
}
