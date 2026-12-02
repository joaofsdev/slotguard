package com.joaofsdev.scheduling.notification.application.port.in;

import com.joaofsdev.scheduling.notification.domain.NotificationType;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

public interface HandleBookingEventUseCase {

    /**
     * Notifies the customer, unless this message was already handled (the same message can be
     * delivered more than once and must produce one notification), or unless it is outdated (events
     * can arrive out of order, and a confirmation must not follow the cancellation).
     */
    Outcome handle(BookingEventReceived event);

    /** @param messageId the broker message id, which is the outbox event id */
    record BookingEventReceived(UUID messageId, NotificationType type, UUID bookingId, UUID customerId,
                                Instant startAt, ZoneId providerTimeZone) {
    }

    enum Outcome {
        SENT,
        /** This message was already handled. */
        DUPLICATE,
        /** An older event that arrived too late: a confirmation after the booking's cancellation was sent. */
        OUTDATED
    }
}
