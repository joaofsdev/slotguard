package com.joaofsdev.scheduling.notification.application.port.out;

import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import java.time.Instant;
import java.util.UUID;

public interface NotificationLog {

    /**
     * Until the current transaction ends, no other transaction can handle a notification of this
     * booking: they wait (bounded by a lock timeout) instead of deciding on stale data.
     */
    void lockBooking(UUID bookingId);

    /** Whether a notification of this type was already sent for the booking (committed). */
    boolean wasSent(UUID bookingId, NotificationType type);

    /** Stores that the notification was sent (without the e-mail address). */
    void record(BookingNotification notification, String channel, Instant sentAt);
}
