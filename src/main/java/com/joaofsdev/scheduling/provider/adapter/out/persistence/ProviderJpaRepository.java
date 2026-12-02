package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ProviderJpaRepository extends JpaRepository<ProviderJpaEntity, UUID> {

    Optional<ProviderJpaEntity> findBySlug(String slug);

    /** PESSIMISTIC_WRITE becomes SELECT ... FOR UPDATE in PostgreSQL. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProviderJpaEntity p where p.id = :id")
    Optional<ProviderJpaEntity> findByIdForUpdate(@Param("id") UUID id);
}
