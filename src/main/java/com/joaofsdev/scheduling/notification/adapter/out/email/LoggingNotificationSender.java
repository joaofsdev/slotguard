package com.joaofsdev.scheduling.notification.adapter.out.email;

import com.joaofsdev.scheduling.notification.application.port.out.NotificationSender;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Default sender: writes one log line instead of sending an e-mail. Ids only, never the address.
 * Active unless slotguard.notification.sender=resend.
 */
@Component
@ConditionalOnProperty(name = "slotguard.notification.sender", havingValue = "log", matchIfMissing = true)
class LoggingNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public String channel() {
        return "log";
    }

    @Override
    public void send(BookingNotification notification) {
        log.info("Notification {} for booking {} to customer {}: {}", notification.type(), notification.bookingId(),
                notification.customerId(), notification.subject());
    }
}
