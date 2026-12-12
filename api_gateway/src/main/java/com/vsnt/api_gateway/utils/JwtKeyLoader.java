package com.vsnt.api_gateway.utils;

import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.WeakKeyException;

import javax.crypto.SecretKey;

final class JwtKeyLoader {

    private JwtKeyLoader() {
    }

    static SecretKey load(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured");
        }
        try {
            byte[] decoded = Decoders.BASE64.decode(value.trim());
            return Keys.hmacShaKeyFor(decoded);
        } catch (DecodingException | WeakKeyException e) {
            throw new IllegalStateException(propertyName + " is not a valid signing key", e);
        }
    }
}
