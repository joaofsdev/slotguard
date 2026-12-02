package com.joaofsdev.scheduling.booking.application.port.out;

import com.joaofsdev.scheduling.booking.domain.BookingEvent;

public interface BookingEventPublisher {

    /**
     * Records the event in the caller's transaction (transactional outbox). It reaches the message
     * broker only after that transaction commits, so a rolled-back booking never announces itself.
     */
    void publish(BookingEvent event);
}
