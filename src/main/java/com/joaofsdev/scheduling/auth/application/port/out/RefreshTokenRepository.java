package com.joaofsdev.scheduling.auth.application.port.out;

import com.joaofsdev.scheduling.auth.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository {

    /**
     * Finds a token by hash and locks its row until the transaction ends, so two concurrent
     * refreshes with the same token run one after the other (only the first can succeed).
     */
    Optional<RefreshToken> findByHashForUpdate(String tokenHash);

    void save(RefreshToken token);

    /** Revokes every still-active token of the family. */
    void revokeFamily(UUID familyId, Instant now);
}
