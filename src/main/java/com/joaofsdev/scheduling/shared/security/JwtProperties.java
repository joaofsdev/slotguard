package com.joaofsdev.scheduling.shared.security;

import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT settings, bound from {@code slotguard.security.jwt.*}.
 *
 * @param secret base64-encoded HMAC key (env JWT_SECRET)
 * @param issuer value of the "iss" claim, checked on every request
 */
@ConfigurationProperties("slotguard.security.jwt")
public record JwtProperties(String secret, String issuer) {

    /** HS256 requires a key at least as long as the hash output: 256 bits. */
    private static final int MIN_KEY_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT secret is missing: set the JWT_SECRET environment variable");
        }
        if (Base64.getDecoder().decode(secret).length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT secret must decode to at least " + MIN_KEY_BYTES + " bytes");
        }
    }

    public SecretKey signingKey() {
        return new SecretKeySpec(Base64.getDecoder().decode(secret), "HmacSHA256");
    }
}
