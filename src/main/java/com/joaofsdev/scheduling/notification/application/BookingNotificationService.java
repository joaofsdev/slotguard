package com.joaofsdev.scheduling.notification.application;

import com.joaofsdev.scheduling.auth.application.port.in.UserContactQuery;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase;
import com.joaofsdev.scheduling.notification.application.port.out.NotificationLog;
import com.joaofsdev.scheduling.notification.application.port.out.NotificationSender;
import com.joaofsdev.scheduling.notification.application.port.out.ProcessedMessages;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The idempotent consumer. Everything happens in one transaction:
 *
 * <ol>
 *   <li>Lock the booking's notifications (advisory lock, waits at most 10 s).</li>
 *   <li>INSERT the message id into processed_message (ON CONFLICT DO NOTHING). No row inserted means
 *       the message was already handled: return DUPLICATE, the listener acks it, nothing is sent.</li>
 *   <li>A confirmation of a booking whose cancellation was already sent is OUTDATED: skipped, but
 *       still marked processed.</li>
 *   <li>Send the notification, then record it in notification_log.</li>
 * </ol>
 *
 * <p>Why step 3 needs step 1. Events of one booking can arrive out of order (ADR 0002): two relays
 * publish in parallel, or a confirmation comes back from the dead letter queue after the
 * cancellation. Checking notification_log alone is "check, then act": a confirmation handled while
 * the cancellation is still being sent (not yet committed) would not see it, and the customer would
 * get "confirmed" after "cancelled". With the lock, the confirmation waits for that transaction to
 * end and then sees its row. Different bookings never wait for each other.
 *
 * If sending fails, the exception rolls back step 1 too, so the retried delivery is not mistaken for
 * a duplicate. Two deliveries of the same message at the same moment: the second INSERT waits for
 * the first transaction on the primary key and then inserts nothing.
 *
 * <p>The send is the one step a rollback cannot undo. If the e-mail goes out and the commit then
 * fails, the redelivered message sends it again. The idempotency key (the message id) lets an e-mail
 * provider that supports it drop that second copy. This is also why the send happens inside the
 * transaction even though it is a network call: done after the commit, a failed send would be lost.
 */
@Service
public class BookingNotificationService implements HandleBookingEventUseCase {

    private final ProcessedMessages processedMessages;
    private final UserContactQuery contacts;
    private final NotificationSender sender;
    private final NotificationLog notificationLog;
    private final Clock clock;

    public BookingNotificationService(ProcessedMessages processedMessages, UserContactQuery contacts,
                                      NotificationSender sender, NotificationLog notificationLog, Clock clock) {
        this.processedMessages = processedMessages;
        this.contacts = contacts;
        this.sender = sender;
        this.notificationLog = notificationLog;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Outcome handle(BookingEventReceived event) {
        Instant now = clock.instant();
        notificationLog.lockBooking(event.bookingId());
        if (!processedMessages.markProcessed(event.messageId(), now)) {
            return Outcome.DUPLICATE;
        }
        if (event.type() == NotificationType.BOOKING_CONFIRMED
                && notificationLog.wasSent(event.bookingId(), NotificationType.BOOKING_CANCELLED)) {
            return Outcome.OUTDATED; // CANCELLED is final: never confirm after it
        }
        String email = contacts.emailOf(event.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer", event.customerId()));
        BookingNotification notification = new BookingNotification(event.messageId(), event.type(), event.bookingId(),
                event.customerId(), email, event.startAt(), event.providerTimeZone());

        sender.send(notification);
        notificationLog.record(notification, sender.channel(), now);
        return Outcome.SENT;
    }
}
