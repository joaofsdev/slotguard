package com.joaofsdev.scheduling.auth.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A stored refresh token. Only the hash of the token value is kept; the value itself is shown to
 * the client once and never stored.
 *
 * <p>Rotation: each successful refresh revokes the token used and issues a new one in the same
 * family. A token is therefore valid for exactly one use.
 */
public final class RefreshToken {

    private final UUID id;
    private final UUID userId;
    private final UUID familyId;
    private final String tokenHash;
    private final Instant expiresAt;
    private Instant revokedAt;
    private final Instant createdAt;

    private RefreshToken(UUID id, UUID userId, UUID familyId, String tokenHash, Instant expiresAt,
                         Instant revokedAt, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.familyId = Objects.requireNonNull(familyId, "familyId");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        this.revokedAt = revokedAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** A new token. A login starts a new family; a refresh passes the family of the token it replaces. */
    public static RefreshToken issue(UUID userId, UUID familyId, String tokenHash, Instant now, Duration ttl) {
        return new RefreshToken(UUID.randomUUID(), userId, familyId, tokenHash, now.plus(ttl), null, now);
    }

    public static RefreshToken restore(UUID id, UUID userId, UUID familyId, String tokenHash, Instant expiresAt,
                                       Instant revokedAt, Instant createdAt) {
        return new RefreshToken(id, userId, familyId, tokenHash, expiresAt, revokedAt, createdAt);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** Half-open: the token is no longer valid at exactly expiresAt. */
    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public void revoke(Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID familyId() {
        return familyId;
    }

    public String tokenHash() {
        return tokenHash;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant revokedAt() {
        return revokedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
