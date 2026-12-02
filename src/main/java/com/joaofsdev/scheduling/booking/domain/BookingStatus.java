package com.joaofsdev.scheduling.booking.domain;

/** Only CONFIRMED bookings block the provider's time (see the WHERE clause of booking_no_overlap). */
public enum BookingStatus {
    CONFIRMED,
    CANCELLED
}
