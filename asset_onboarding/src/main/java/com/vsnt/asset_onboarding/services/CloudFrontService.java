package com.vsnt.asset_onboarding.services;


import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.vsnt.asset_onboarding.CDNService;
import com.vsnt.asset_onboarding.SecuredCDNService;
import com.vsnt.asset_onboarding.config.CDNSecurityConfig;
import com.vsnt.asset_onboarding.dtos.security.SignedCookie;
import com.vsnt.asset_onboarding.exceptions.APIException;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class CloudFrontService implements CDNService , SecuredCDNService {
    private static final Logger log = LoggerFactory.getLogger(CloudFrontService.class);

    public CloudFrontService(CDNSecurityConfig cdnSecurityConfig) {
        this.cdnSecurityConfig = cdnSecurityConfig;
    }

    @Override
    public byte[] fetchSecure(String path) {
        String signedURL = generateSignedURL(path);
        log.debug("Signed URL: {}", signedURL);
        return fetch(signedURL);
    }

    private final CDNSecurityConfig cdnSecurityConfig;
    private final HttpClient httpClient =
            HttpClient.newHttpClient();
    public byte[] fetchFromCDN(String path) {
        String signedURL = generateSignedURL(path);
        log.debug("Signed URL: {}", signedURL);
        return fetch(signedURL);
    }
    public byte[] fetch(String url) {

        try {

            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .GET()
                            .build();

            HttpResponse<byte[]> response =
                    httpClient.send(
                            request,
                            HttpResponse.BodyHandlers.ofByteArray()
                    );

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                // Never return an error payload as if it were the requested object (e.g. an
                // S3/CloudFront error document would silently become an invalid AES key).
                throw new InternalServerError(
                        "CDN request for " + url + " failed with HTTP " + response.statusCode()
                );
            }

            return response.body();

        } catch (APIException e) {
            throw e;
        } catch (Exception e) {
            log.error("CDN request failed: {}", url, e);
            throw new InternalServerError("CDN request for " + url + " failed", e);
        }
    }
    public String generateSignedURLWildcard(String path)
    {
    return cdnSecurityConfig.generateSignedURL(path,true);
    }
    public SignedCookie generateCookies()  {
    return cdnSecurityConfig.generateSignedCookie();
    }
    private String generateSignedURL(String path)
    {
        return cdnSecurityConfig.generateSignedURL(path);
    }
}
