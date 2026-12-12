package com.vsnt.api_gateway.utils;

import com.vsnt.api_gateway.config.dtos.UserDetailsImpl;
import com.vsnt.api_gateway.config.exceptions.InvalidTokenException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.function.Function;

/**
 * Verifies user session tokens issued by the user service.
 * Delivery tokens are verified by {@link DeliveryJWTService} with a different key.
 */
@Service
public class JWTService {
    private static final String ISSUER = "vsnt-user";
    private static final String AUDIENCE = "vsnt-gateway";

    private final SecretKey secretKey;

    public JWTService(@Value("${app.security.jwt.user-secret}") String secret) {
        this.secretKey = JwtKeyLoader.load(secret, "app.security.jwt.user-secret");
    }

    public String extractUserName(String token) {
        return extractClaims(token, Claims::getSubject);
    }

    public <T> T extractClaims(String token, Function<Claims,T> claimResolver) {
        Claims claims = extractClaims(token);
        return claimResolver.apply(claims);
    }

    private Claims extractClaims(String token) {
        return Jwts
                .parser()
                .verifyWith(secretKey)
                .requireIssuer(ISSUER)
                .requireAudience(AUDIENCE)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isTokenValid(String token, UserDetails userDetails) {
        final String userName = extractUserName(token);
        return (userName.equals(userDetails.getUsername()) && !isTokenExpired(token) && isAccessToken(token));
    }

    public Mono<UserDetails> validate(String token) {
        if(isTokenExpired(token) || !isAccessToken(token) || !isEmailVerified(token)) {
           return Mono.error(new InvalidTokenException());
        }
        UserDetails ud = new UserDetailsImpl(extractUserName(token));
        return Mono.just(ud);
    }

    public boolean isTokenExpired(String token) {
        return extractExpiration(token).before(new Date());
    }

    private boolean isAccessToken(String token) {
        return "access".equals(extractClaims(token, claims -> claims.get("token_use", String.class)));
    }

    private boolean isEmailVerified(String token) {
        return Boolean.TRUE.equals(extractClaims(token, claims -> claims.get("email_verified", Boolean.class)));
    }

    private Date extractExpiration(String token) {
        return extractClaims(token, Claims::getExpiration);
    }
}
