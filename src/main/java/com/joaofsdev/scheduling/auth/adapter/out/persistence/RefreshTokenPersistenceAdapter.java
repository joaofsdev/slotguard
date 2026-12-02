package com.joaofsdev.scheduling.auth.adapter.out.persistence;

import com.joaofsdev.scheduling.auth.application.port.out.RefreshTokenRepository;
import com.joaofsdev.scheduling.auth.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class RefreshTokenPersistenceAdapter implements RefreshTokenRepository {

    private final RefreshTokenJpaRepository repository;

    RefreshTokenPersistenceAdapter(RefreshTokenJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<RefreshToken> findByHashForUpdate(String tokenHash) {
        return repository.findByHashForUpdate(tokenHash).map(RefreshTokenJpaEntity::toDomain);
    }

    @Override
    public void save(RefreshToken token) {
        repository.save(RefreshTokenJpaEntity.fromDomain(token));
    }

    @Override
    public void revokeFamily(UUID familyId, Instant now) {
        repository.revokeFamily(familyId, now);
    }
}
