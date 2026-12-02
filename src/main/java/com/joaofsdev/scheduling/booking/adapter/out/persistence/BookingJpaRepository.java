package com.joaofsdev.scheduling.booking.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface BookingJpaRepository extends JpaRepository<BookingJpaEntity, UUID> {

    /**
     * Any lock wait in the rest of this transaction (the advisory lock below, row locks taken by
     * foreign-key checks, the exclusion-constraint check) fails with SQLState 55P03 after 2 seconds
     * instead of holding a pooled connection indefinitely. SET LOCAL ends with the transaction.
     */
    @Modifying
    @Query(value = "SET LOCAL lock_timeout = '2s'", nativeQuery = true)
    void limitLockWaitsTo2Seconds();

    /**
     * Waits until no other transaction holds this provider's booking lock, then holds it until this
     * transaction commits or rolls back (an advisory lock: it locks no row, only this pair of numbers).
     * Two-key form: (namespace, hashtext(provider id)). Two providers sharing a hash would only queue
     * behind each other, never break anything.
     */
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(:namespace, hashtext(CAST(:providerId AS text)))",
            nativeQuery = true)
    int lockBookingsOfProvider(@Param("namespace") int namespace, @Param("providerId") UUID providerId);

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
