package com.vsnt.user.services;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;

/**
 * Validates the user session at the owning service boundary. This prevents a
 * direct service caller from selecting an identity with X-USER-ID.
 */
@Service
public class UserSessionIdentityService {
    private static final String ISSUER = "vsnt-user";
    private static final String AUDIENCE = "vsnt-gateway";

    private final SecretKey key;

    public UserSessionIdentityService(@Value("${app.security.jwt.user-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.security.jwt.user-secret must be configured");
        }
        try {
            this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret.trim()));
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException("app.security.jwt.user-secret is not a valid signing key", e);
        }
    }

    public String requireUserId(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            throw unauthorized();
        }

        String token = authorizationHeader.substring("Bearer ".length()).trim();
        if (token.isEmpty()) {
            throw unauthorized();
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(ISSUER)
                    .requireAudience(AUDIENCE)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            String subject = claims.getSubject();
            if (subject == null || subject.isBlank()
                    || claims.getExpiration() == null
                    || !claims.getExpiration().after(new java.util.Date())
                    || !"access".equals(claims.get("token_use", String.class))) {
                throw unauthorized();
            }
            return subject;
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RuntimeException e) {
            throw unauthorized();
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid user session is required");
    }
}
