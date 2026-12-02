package com.joaofsdev.scheduling.booking.adapter.out.persistence;

import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.BookingStatus;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "booking")
class BookingJpaEntity {

    @Id
    private UUID id;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(name = "offering_id", nullable = false)
    private UUID offeringId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Optimistic locking. Hibernate adds "WHERE version = ?" to every UPDATE and increments it;
     * zero updated rows means someone changed the booking since we read it.
     *
     * <p>Also tells Spring Data whether the entity is new: a null version means "never saved",
     * so save() runs a plain INSERT (persist) instead of SELECT + INSERT (merge).
     */
    @Version
    private Long version;

    protected BookingJpaEntity() {
        // required by JPA
    }

    static BookingJpaEntity fromDomain(Booking booking) {
        BookingJpaEntity entity = new BookingJpaEntity();
        entity.id = booking.id();
        entity.providerId = booking.providerId();
        entity.offeringId = booking.offeringId();
        entity.customerId = booking.customerId();
        entity.startAt = booking.startAt();
        entity.endAt = booking.endAt();
        entity.status = booking.status();
        entity.createdAt = booking.createdAt();
        entity.version = booking.version();
        return entity;
    }

    Booking toDomain() {
        return Booking.restore(id, providerId, offeringId, customerId, new TimeSlot(startAt, endAt), status,
                createdAt, version);
    }

    TimeSlot time() {
        return new TimeSlot(startAt, endAt);
    }
}
