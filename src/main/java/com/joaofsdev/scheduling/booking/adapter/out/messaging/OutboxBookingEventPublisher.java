package com.joaofsdev.scheduling.booking.adapter.out.messaging;

import com.joaofsdev.scheduling.booking.application.port.out.BookingEventPublisher;
import com.joaofsdev.scheduling.booking.domain.BookingEvent;
import com.joaofsdev.scheduling.shared.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Turns booking events into outbox rows. The JSON written here is the contract with consumers
 * (event types {@value #CONFIRMED} and {@value #CANCELLED}); change it only in a compatible way.
 */
@Component
class OutboxBookingEventPublisher implements BookingEventPublisher {

    static final String AGGREGATE_TYPE = "booking";
    static final String CONFIRMED = "booking.confirmed";
    static final String CANCELLED = "booking.cancelled";

    private final OutboxWriter outbox;

    OutboxBookingEventPublisher(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    @Override
    public void publish(BookingEvent event) {
        String eventType = switch (event.type()) {
            case CONFIRMED -> CONFIRMED;
            case CANCELLED -> CANCELLED;
        };
        outbox.append(AGGREGATE_TYPE, event.bookingId(), eventType, Payload.from(event));
    }

    /** Version 1 of the booking event payload. */
    record Payload(UUID bookingId, UUID providerId, UUID customerId, UUID offeringId, Instant startAt,
                   Instant endAt, String providerTimeZone, Instant occurredAt) {

        static Payload from(BookingEvent event) {
            return new Payload(event.bookingId(), event.providerId(), event.customerId(), event.offeringId(),
                    event.startAt(), event.endAt(), event.providerTimeZone().getId(), event.occurredAt());
        }
    }
}
