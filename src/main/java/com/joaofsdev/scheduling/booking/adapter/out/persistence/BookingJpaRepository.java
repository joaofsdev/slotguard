package com.joaofsdev.scheduling.booking.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface BookingJpaRepository extends JpaRepository<BookingJpaEntity, UUID> {

    /** Two half-open intervals overlap when each starts before the other ends. */
    @Query("""
            select b from BookingJpaEntity b
            where b.providerId = :providerId
              and b.status = com.joaofsdev.scheduling.booking.domain.BookingStatus.CONFIRMED
              and b.startAt < :to and b.endAt > :from
            """)
    List<BookingJpaEntity> findConfirmedOverlapping(@Param("providerId") UUID providerId,
                                                    @Param("from") Instant from, @Param("to") Instant to);

    /** Served by booking_provider_start_idx (provider_id, start_at). */
    Page<BookingJpaEntity> findByProviderIdAndStartAtGreaterThanEqualAndStartAtLessThan(
            UUID providerId, Instant from, Instant to, Pageable pageable);

    /** Served by booking_customer_start_idx (customer_id, start_at DESC). */
    Page<BookingJpaEntity> findByCustomerId(UUID customerId, Pageable pageable);
}
