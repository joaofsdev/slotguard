package com.joaofsdev.scheduling.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingNotificationTest {

    private static final UUID BOOKING = UUID.fromString("6f1c1e3a-0000-4000-8000-000000000001");

    @Test
    void shouldShowTheStartInTheProvidersTimeZone() {
        BookingNotification notification = notification(NotificationType.BOOKING_CONFIRMED);

        assertThat(notification.subject()).isEqualTo("Your booking is confirmed");
        // 13:00 UTC is 10:00 in Sao Paulo (UTC-3).
        assertThat(notification.text()).isEqualTo("Your booking on Tuesday, 8 January 2030 at 10:00 "
                + "(America/Sao_Paulo) is confirmed. Booking reference: " + BOOKING + ".");
    }

    @Test
    void shouldDescribeACancellation() {
        BookingNotification notification = notification(NotificationType.BOOKING_CANCELLED);

        assertThat(notification.subject()).isEqualTo("Your booking was cancelled");
        assertThat(notification.text()).contains("was cancelled");
    }

    @Test
    void shouldKeepTheEmailAddressOutOfToString() {
        assertThat(notification(NotificationType.BOOKING_CONFIRMED).toString()).doesNotContain("bob@example.com");
    }

    private static BookingNotification notification(NotificationType type) {
        return new BookingNotification(UUID.randomUUID(), type, BOOKING, UUID.randomUUID(), "bob@example.com",
                Instant.parse("2030-01-08T13:00:00Z"), ZoneId.of("America/Sao_Paulo"));
    }
}
