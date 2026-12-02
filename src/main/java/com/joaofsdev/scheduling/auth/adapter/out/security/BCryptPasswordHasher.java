package com.joaofsdev.scheduling.auth.adapter.out.security;

import com.joaofsdev.scheduling.auth.application.AuthProperties;
import com.joaofsdev.scheduling.auth.application.port.out.PasswordHasher;
import com.joaofsdev.scheduling.auth.domain.PasswordPolicy;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

/** BCrypt: a random salt per password and a tunable cost, both stored inside the hash string. */
@Component
class BCryptPasswordHasher implements PasswordHasher {

    private final BCryptPasswordEncoder encoder;

    BCryptPasswordHasher(AuthProperties properties) {
        this.encoder = new BCryptPasswordEncoder(properties.bcryptStrength());
    }

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    /** A password longer than BCrypt can read can never have been registered, so it never matches. */
    @Override
    public boolean matches(String rawPassword, String hash) {
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            return false;
        }
        return encoder.matches(rawPassword, hash);
    }
}
