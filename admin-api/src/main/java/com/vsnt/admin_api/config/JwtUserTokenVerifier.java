package com.vsnt.admin_api.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;

@Component
public class JwtUserTokenVerifier {
    private static final String ISSUER = "vsnt-user";
    private static final String AUDIENCE = "vsnt-gateway";

    private final SecretKey key;

    public JwtUserTokenVerifier(@Value("${app.security.jwt.user-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.security.jwt.user-secret must be configured");
        }
        try {
            this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret.trim()));
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException("app.security.jwt.user-secret is not a valid signing key", e);
        }
    }

    public String verifyAndGetSubject(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            throw new InvalidUserTokenException();
        }

        String token = authorizationHeader.substring("Bearer ".length()).trim();
        if (token.isEmpty()) {
            throw new InvalidUserTokenException();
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
                throw new InvalidUserTokenException();
            }
            return subject;
        } catch (InvalidUserTokenException e) {
            throw e;
        } catch (RuntimeException e) {
            // Do not include the token or parser details in the public error.
            throw new InvalidUserTokenException();
        }
    }

    public static final class InvalidUserTokenException extends RuntimeException {
        public InvalidUserTokenException() {
            super("A valid user session is required");
        }
    }
}
