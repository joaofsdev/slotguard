package com.joaofsdev.scheduling.notification.application.port.out;

import com.joaofsdev.scheduling.notification.domain.BookingNotification;

/** Delivers a notification. Throws if it could not; the message is then retried. */
public interface NotificationSender {

    /** Recorded in notification_log, e.g. "log" or "email". */
    String channel();

    void send(BookingNotification notification);
}
