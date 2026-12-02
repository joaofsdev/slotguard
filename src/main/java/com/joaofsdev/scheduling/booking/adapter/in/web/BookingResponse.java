package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.BookingStatus;
import java.time.Instant;
import java.util.UUID;

/** Times are UTC instants. */
record BookingResponse(UUID id, UUID providerId, UUID offeringId, UUID customerId, Instant startAt, Instant endAt,
                       BookingStatus status, Instant createdAt) {

    static BookingResponse from(Booking booking) {
        return new BookingResponse(booking.id(), booking.providerId(), booking.offeringId(), booking.customerId(),
                booking.startAt(), booking.endAt(), booking.status(), booking.createdAt());
    }
}
