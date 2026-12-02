package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.application.port.out.AvailabilityRepository;
import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class AvailabilityPersistenceAdapter implements AvailabilityRepository {

    private final WeeklyAvailabilityJpaRepository repository;

    AvailabilityPersistenceAdapter(WeeklyAvailabilityJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public WeeklyAvailability findByProvider(UUID providerId) {
        return new WeeklyAvailability(providerId, repository.findByProviderId(providerId).stream()
                .map(WeeklyAvailabilityJpaEntity::toDomain)
                .toList());
    }

    @Override
    public void replace(WeeklyAvailability availability) {
        repository.deleteAllByProvider(availability.providerId());
        repository.saveAll(availability.windows().stream()
                .map(window -> WeeklyAvailabilityJpaEntity.fromDomain(availability.providerId(), window))
                .toList());
    }
}
