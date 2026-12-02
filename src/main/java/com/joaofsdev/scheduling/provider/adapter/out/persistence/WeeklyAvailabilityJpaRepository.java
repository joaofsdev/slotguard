package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface WeeklyAvailabilityJpaRepository extends JpaRepository<WeeklyAvailabilityJpaEntity, UUID> {

    List<WeeklyAvailabilityJpaEntity> findByProviderId(UUID providerId);

    /**
     * Bulk delete, executed immediately as one SQL statement.
     *
     * <p>A derived deleteByProviderId would load the rows and remove them one by one at flush time.
     * Hibernate flushes inserts BEFORE deletes, so the new windows would be inserted while the old
     * ones still exist, and the exclusion constraint would reject any window that overlaps an old one.
     */
    @Modifying
    @Query("delete from WeeklyAvailabilityJpaEntity w where w.providerId = :providerId")
    void deleteAllByProvider(@Param("providerId") UUID providerId);
}
