package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.application.port.out.OfferingRepository;
import com.joaofsdev.scheduling.provider.domain.Offering;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class OfferingPersistenceAdapter implements OfferingRepository {

    private final OfferingJpaRepository repository;

    OfferingPersistenceAdapter(OfferingJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Offering> findActiveById(UUID id) {
        return repository.findByIdAndArchivedAtIsNull(id).map(OfferingJpaEntity::toDomain);
    }

    @Override
    public List<Offering> findActiveByProvider(UUID providerId) {
        return repository.findByProviderIdAndArchivedAtIsNullOrderByCreatedAtAsc(providerId).stream()
                .map(OfferingJpaEntity::toDomain)
                .toList();
    }

    @Override
    public void save(Offering offering) {
        repository.save(OfferingJpaEntity.fromDomain(offering));
    }
}
