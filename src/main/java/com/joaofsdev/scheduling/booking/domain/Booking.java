package com.joaofsdev.scheduling.booking.domain;

import com.joaofsdev.scheduling.shared.error.ConflictException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A customer's reservation of a provider's time.
 *
 * <p>Note what this class does NOT do: it does not check whether the time is still free. Another
 * request could take it between that check and the insert. Overlap is decided by the database
 * (booking_no_overlap), and the adapter reports a rejection as SlotAlreadyTakenException.
 *
 * <p>{@code version} is the optimistic-locking counter of the stored row: null for a booking not yet
 * saved. It travels with the object so a cancel based on an outdated read is rejected on save.
 */
public final class Booking {

    private final UUID id;
    private final UUID providerId;
    private final UUID offeringId;
    private final UUID customerId;
    private final TimeSlot time;
    private BookingStatus status;
    private final Instant createdAt;
    private final Long version;

    private Booking(UUID id, UUID providerId, UUID offeringId, UUID customerId, TimeSlot time,
                    BookingStatus status, Instant createdAt, Long version) {
        this.id = Objects.requireNonNull(id, "id");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.offeringId = Objects.requireNonNull(offeringId, "offeringId");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.time = Objects.requireNonNull(time, "time");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.version = version;
    }

    /** A new confirmed booking. The caller has already checked the slot against the provider's availability. */
    public static Booking confirm(UUID providerId, UUID offeringId, UUID customerId, TimeSlot time, Instant now) {
        return new Booking(UUID.randomUUID(), providerId, offeringId, customerId, time,
                BookingStatus.CONFIRMED, now, null);
    }

    public static Booking restore(UUID id, UUID providerId, UUID offeringId, UUID customerId, TimeSlot time,
                                  BookingStatus status, Instant createdAt, Long version) {
        return new Booking(id, providerId, offeringId, customerId, time, status, createdAt, version);
    }

    /**
     * Cancels the booking, which frees its time (the exclusion constraint only covers CONFIRMED rows).
     * A booking that has already started belongs to history and can no longer be cancelled.
     *
     * <p>Both refusals are 409: the request itself is fine (cancel this booking), it is the booking's
     * current state that does not allow it.
     */
    public void cancel(Instant now) {
        if (status == BookingStatus.CANCELLED) {
            throw new ConflictException("booking-already-cancelled", "Booking %s is already cancelled".formatted(id));
        }
        if (!now.isBefore(time.start())) {
            throw new ConflictException("booking-already-started",
                    "Booking %s has already started and cannot be cancelled".formatted(id));
        }
        status = BookingStatus.CANCELLED;
    }

    /** Both parties of a booking may see and cancel it. */
    public boolean involves(UUID userId) {
        return customerId.equals(userId) || providerId.equals(userId);
    }

    public UUID id() {
        return id;
    }

    public UUID providerId() {
        return providerId;
    }

    public UUID offeringId() {
        return offeringId;
    }

    public UUID customerId() {
        return customerId;
    }

    public Instant startAt() {
        return time.start();
    }

    public Instant endAt() {
        return time.end();
    }

    public BookingStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Long version() {
        return version;
    }
}
