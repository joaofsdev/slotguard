package com.joaofsdev.scheduling.notification.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * A message to a customer about one of their bookings.
 *
 * @param idempotencyKey the id of the message that caused it; an e-mail provider that supports
 *                       idempotency keys sends at most one e-mail per key
 * @param startAt        shown in the provider's time zone, the time the appointment really happens
 */
public record BookingNotification(UUID idempotencyKey, NotificationType type, UUID bookingId, UUID customerId,
                                  String recipientEmail, Instant startAt, ZoneId timeZone) {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy 'at' HH:mm", Locale.ENGLISH);

    public BookingNotification {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(customerId, "customerId");
        Objects.requireNonNull(recipientEmail, "recipientEmail");
        Objects.requireNonNull(startAt, "startAt");
        Objects.requireNonNull(timeZone, "timeZone");
    }

    public String subject() {
        return switch (type) {
            case BOOKING_CONFIRMED -> "Your booking is confirmed";
            case BOOKING_CANCELLED -> "Your booking was cancelled";
        };
    }

    public String text() {
        String when = WHEN.format(startAt.atZone(timeZone)) + " (" + timeZone.getId() + ")";
        return switch (type) {
            case BOOKING_CONFIRMED -> "Your booking on " + when + " is confirmed. Booking reference: " + bookingId + ".";
            case BOOKING_CANCELLED -> "Your booking on " + when + " was cancelled. Booking reference: " + bookingId + ".";
        };
    }

    /** Without the e-mail address: this object may end up in a log line or an exception message. */
    @Override
    public String toString() {
        return "BookingNotification[type=" + type + ", bookingId=" + bookingId + ", customerId=" + customerId + "]";
    }
}
