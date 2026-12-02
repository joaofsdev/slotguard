package com.joaofsdev.scheduling.notification.application.port.out;

import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import java.time.Instant;

public interface NotificationLog {

    /** Stores that the notification was sent (without the e-mail address). */
    void record(BookingNotification notification, String channel, Instant sentAt);
}
