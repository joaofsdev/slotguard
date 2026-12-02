package com.joaofsdev.scheduling.booking.application.port.in;

import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import java.time.Instant;
import java.util.UUID;

public interface BookingUseCase {

    /** Books the offering at startAt. The end is computed from the offering's duration. */
    Booking book(BookCommand command);

    /** Cancels a booking the user is part of (as customer or as provider). */
    Booking cancel(UUID userId, UUID bookingId);

    /** Bookings of the provider that start in [from, to), oldest first, any status. */
    PageResult<Booking> listForProvider(UUID providerId, Instant from, Instant to, PageQuery page);

    /** Bookings of the customer, newest first, any status. */
    PageResult<Booking> listForCustomer(UUID customerId, PageQuery page);

    record BookCommand(UUID customerId, UUID offeringId, Instant startAt) {
    }
}
