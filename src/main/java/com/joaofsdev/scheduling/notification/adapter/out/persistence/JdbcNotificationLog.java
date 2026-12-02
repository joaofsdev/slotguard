package com.joaofsdev.scheduling.notification.adapter.out.persistence;

import com.joaofsdev.scheduling.notification.application.port.out.NotificationLog;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.joaofsdev.scheduling.shared.persistence.AdvisoryLockNamespaces;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class JdbcNotificationLog implements NotificationLog {

    private final JdbcClient jdbc;

    JdbcNotificationLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Same pattern as the booking insert (ADR 0001): a transaction-scoped advisory lock, two-key
     * form, released at commit or rollback. The timeout is longer than the slowest send (2 s connect +
     * 5 s read), so a waiting delivery normally gets the lock; past it, 55P03 fails the attempt and the
     * listener retries it.
     */
    @Override
    public void lockBooking(UUID bookingId) {
        jdbc.sql("SET LOCAL lock_timeout = '10s'").update();
        jdbc.sql("SELECT 1 FROM pg_advisory_xact_lock(:namespace, hashtext(CAST(:bookingId AS text)))")
                .param("namespace", AdvisoryLockNamespaces.BOOKING_NOTIFICATION)
                .param("bookingId", bookingId)
                .query(Integer.class)
                .single();
    }

    @Override
    public boolean wasSent(UUID bookingId, NotificationType type) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM notification_log WHERE booking_id = :bookingId AND type = :type)")
                .param("bookingId", bookingId)
                .param("type", type.name())
                .query(Boolean.class)
                .single();
    }

    @Override
    public void record(BookingNotification notification, String channel, Instant sentAt) {
        jdbc.sql("""
                        INSERT INTO notification_log (id, message_id, booking_id, customer_id, type, channel, sent_at)
                        VALUES (:id, :messageId, :bookingId, :customerId, :type, :channel, :sentAt)
                        """)
                .param("id", UUID.randomUUID())
                .param("messageId", notification.idempotencyKey())
                .param("bookingId", notification.bookingId())
                .param("customerId", notification.customerId())
                .param("type", notification.type().name())
                .param("channel", channel)
                .param("sentAt", sentAt.atOffset(ZoneOffset.UTC))
                .update();
    }
}
