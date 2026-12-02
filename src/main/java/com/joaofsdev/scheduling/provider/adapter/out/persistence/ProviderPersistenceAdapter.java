package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.Provider;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ProviderPersistenceAdapter implements ProviderRepository {

    private final ProviderJpaRepository repository;

    ProviderPersistenceAdapter(ProviderJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Provider> findById(UUID id) {
        return repository.findById(id).map(ProviderJpaEntity::toDomain);
    }

    @Override
    public Optional<Provider> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(ProviderJpaEntity::toDomain);
    }
}
