package com.vsnt.asset_onboarding.config;

import com.vsnt.asset_onboarding.dtos.security.SignedCookie;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import software.amazon.awssdk.services.cloudfront.CloudFrontUtilities;
import software.amazon.awssdk.services.cloudfront.cookie.CookiesForCannedPolicy;
import software.amazon.awssdk.services.cloudfront.model.CannedSignerRequest;

import java.nio.file.Paths;
import java.util.Date;

public abstract class CDNSecurityConfig {
    protected final String keyPairId = Secrets.CLOUDFRONT_KEY_PAIR_ID;
    protected final String privateKeyPath = Secrets.PRIVATE_KEY_PATH;
    protected final String resourceURL = Secrets.CDN_RESOURCE_URL;
    protected static final CloudFrontUtilities cloudFrontUtilities = CloudFrontUtilities.create();
    public abstract String generateSignedURL(String path , boolean wildcard);
    public abstract   String generateSignedURL(String path);

    /**
     * Joins the configured CDN base URL and a resource path, inserting exactly one slash.
     * Fails with an actionable message instead of building a relative URL such as
     * "nullkeys/1_.key" when CDN_RESOURCE_URL is missing, which used to surface later as
     * "URI with undefined scheme".
     */
    protected static String joinResourceUrl(String baseUrl, String path) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new InternalServerError(
                    "CDN_RESOURCE_URL is not configured; cannot build a CDN URL for '" + path
                            + "'. Set the CDN_RESOURCE_URL environment variable to the CDN origin, e.g. https://cdn.example.com/"
            );
        }
        String base = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        String normalizedPath = path == null ? "" : (path.startsWith("/") ? path.substring(1) : path);
        return base + normalizedPath;
    }
    public SignedCookie generateSignedCookie() {
        Date expiration = new Date(System.currentTimeMillis() + 3600000);
        CannedSignerRequest request = null;
        try {
            request = CannedSignerRequest.builder()
                    .keyPairId(keyPairId)
                    .privateKey(Paths.get(privateKeyPath))
                    .resourceUrl(resourceURL)
                    .expirationDate(expiration.toInstant())
                    .build();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }


        CookiesForCannedPolicy cldCookie =  cloudFrontUtilities.getCookiesForCannedPolicy(request);
        return SignedCookie.builder()
                .expires(cldCookie.expiresHeaderValue())
                .keyPairId(cldCookie.keyPairIdHeaderValue())
                .signature(cldCookie.signatureHeaderValue())
                .build();
    }
//    public SignedCookie gen
}
