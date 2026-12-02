package com.joaofsdev.scheduling.notification.adapter.out.persistence;

import com.joaofsdev.scheduling.notification.application.port.out.NotificationLog;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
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
