package com.joaofsdev.scheduling.booking.application.port.out;

import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository {

    /** Throws SlotAlreadyTakenException when a confirmed booking of the same provider overlaps. */
    void insert(Booking booking);

    /** Throws ConflictException("booking-modified-concurrently") if the row changed since it was read. */
    void update(Booking booking);

    Optional<Booking> findById(UUID id);

    /** Time taken by confirmed bookings of the provider that overlap [from, to). */
    List<TimeSlot> findConfirmedOverlapping(UUID providerId, Instant from, Instant to);

    PageResult<Booking> findByProviderStartingBetween(UUID providerId, Instant from, Instant to, PageQuery page);

    PageResult<Booking> findByCustomer(UUID customerId, PageQuery page);
}
