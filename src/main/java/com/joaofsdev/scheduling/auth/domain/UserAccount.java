package com.joaofsdev.scheduling.auth.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Login credentials and role. passwordHash is always a BCrypt hash, never the password itself.
 * The e-mail is stored normalized (trimmed, lower case), so "Ana@X.com" and "ana@x.com" are the
 * same account.
 */
public record UserAccount(UUID id, String email, String passwordHash, Role role, Instant createdAt) {

    public UserAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(passwordHash, "passwordHash");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public static UserAccount register(String email, String passwordHash, Role role, Instant now) {
        return new UserAccount(UUID.randomUUID(), normalizeEmail(email), passwordHash, role, now);
    }

    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
