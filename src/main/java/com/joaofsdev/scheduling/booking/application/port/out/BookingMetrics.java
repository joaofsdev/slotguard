package com.joaofsdev.scheduling.booking.application.port.out;

/** Business counters of the booking module, exposed at /actuator/prometheus. */
public interface BookingMetrics {

    /** A booking was created. Counted only once its transaction commits. */
    void bookingCreated();

    /** A booking was refused because the slot was already taken (HTTP 409). */
    void slotConflict();
}
