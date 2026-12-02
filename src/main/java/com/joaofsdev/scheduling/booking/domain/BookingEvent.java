package com.joaofsdev.scheduling.booking.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * Something that happened to a booking and that other modules may react to (the notification
 * module sends a confirmation or a cancellation notice). Ids and times only: no names, no e-mails,
 * so no personal data is copied into the outbox or the broker.
 *
 * @param providerTimeZone lets a consumer show the time as the provider's local time
 */
public record BookingEvent(Type type, UUID bookingId, UUID providerId, UUID customerId, UUID offeringId,
                           Instant startAt, Instant endAt, ZoneId providerTimeZone, Instant occurredAt) {

    public enum Type { CONFIRMED, CANCELLED }

    public BookingEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(providerTimeZone, "providerTimeZone");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public static BookingEvent confirmed(Booking booking, ZoneId providerTimeZone, Instant now) {
        return of(Type.CONFIRMED, booking, providerTimeZone, now);
    }

    public static BookingEvent cancelled(Booking booking, ZoneId providerTimeZone, Instant now) {
        return of(Type.CANCELLED, booking, providerTimeZone, now);
    }

    private static BookingEvent of(Type type, Booking booking, ZoneId zone, Instant now) {
        return new BookingEvent(type, booking.id(), booking.providerId(), booking.customerId(), booking.offeringId(),
                booking.startAt(), booking.endAt(), zone, now);
    }
}
