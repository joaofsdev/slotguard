package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OfferingJpaRepository extends JpaRepository<OfferingJpaEntity, UUID> {

    Optional<OfferingJpaEntity> findByIdAndArchivedAtIsNull(UUID id);

    List<OfferingJpaEntity> findByProviderIdAndArchivedAtIsNullOrderByCreatedAtAsc(UUID providerId);
}
