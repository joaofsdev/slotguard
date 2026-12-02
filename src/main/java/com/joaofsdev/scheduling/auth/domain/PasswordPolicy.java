package com.joaofsdev.scheduling.auth.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.nio.charset.StandardCharsets;

/**
 * Password rules checked at registration.
 *
 * <p>The maximum is in BYTES, not characters, because BCrypt only reads the first 72 bytes of its
 * input. A longer password would be silently truncated: two passwords that share the first 72 bytes
 * would both be accepted. With accented letters or emoji, 72 characters can be well over 72 bytes,
 * so a character-based @Size in the DTO is not enough on its own.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    public static void check(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new BusinessRuleException("weak-password",
                    "Password must have at least " + MIN_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new BusinessRuleException("password-too-long",
                    "Password must be at most " + MAX_BYTES + " bytes in UTF-8");
        }
    }
}
