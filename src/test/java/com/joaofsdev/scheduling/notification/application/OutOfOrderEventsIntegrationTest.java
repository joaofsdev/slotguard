package com.joaofsdev.scheduling.notification.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.BookingEventReceived;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.Outcome;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.joaofsdev.scheduling.shared.persistence.AdvisoryLockNamespaces;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Events of one booking can arrive out of order. A confirmation that arrives after the booking's
 * cancellation was sent must not reach the customer: "confirmed" after "cancelled" would be wrong.
 */
class OutOfOrderEventsIntegrationTest extends IntegrationTest {

    private static final Instant START = Instant.parse("2030-01-08T13:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    @Autowired
    private HandleBookingEventUseCase useCase;

    @Autowired
    private DataSource dataSource;

    private UUID bookingId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        bookingId = UUID.randomUUID();
        customerId = given.customer("bob@example.com");
    }

    @Test
    void shouldSkipAConfirmationThatArrivesAfterTheCancellation() {
        assertThat(useCase.handle(event(NotificationType.BOOKING_CANCELLED))).isEqualTo(Outcome.SENT);

        assertThat(useCase.handle(event(NotificationType.BOOKING_CONFIRMED))).isEqualTo(Outcome.OUTDATED);

        assertThat(sentTypes()).containsExactly("BOOKING_CANCELLED");
        // Handled all the same: a redelivery of the late confirmation is a plain duplicate.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_message", Integer.class)).isEqualTo(2);
    }

    @Test
    void shouldNotifyBothWhenTheyArriveInOrder() {
        assertThat(useCase.handle(event(NotificationType.BOOKING_CONFIRMED))).isEqualTo(Outcome.SENT);
        assertThat(useCase.handle(event(NotificationType.BOOKING_CANCELLED))).isEqualTo(Outcome.SENT);

        assertThat(sentTypes()).containsExactlyInAnyOrder("BOOKING_CONFIRMED", "BOOKING_CANCELLED");
    }

    @Test
    void shouldNotSkipTheConfirmationOfAnotherBooking() {
        useCase.handle(event(NotificationType.BOOKING_CANCELLED));
        bookingId = UUID.randomUUID();

        assertThat(useCase.handle(event(NotificationType.BOOKING_CONFIRMED))).isEqualTo(Outcome.SENT);
    }

    /**
     * The race the lock exists for. Another transaction holds the booking's lock, as the consumer of
     * a cancellation does while it sends the e-mail and has not committed yet. A confirmation handled
     * now must wait, not decide on the old state (no cancellation yet) and send. Once the
     * cancellation commits, the confirmation sees it and is skipped.
     */
    @Test
    void shouldWaitForACancellationStillBeingSentAndThenSkipTheConfirmation() throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             Connection cancellation = dataSource.getConnection()) {
            cancellation.setAutoCommit(false);
            try (PreparedStatement lock = cancellation.prepareStatement(
                    "SELECT pg_advisory_xact_lock(?, hashtext(?::text))")) {
                lock.setInt(1, AdvisoryLockNamespaces.BOOKING_NOTIFICATION);
                lock.setString(2, bookingId.toString());
                lock.execute();
            }

            Future<Outcome> confirmation = executor.submit(() -> useCase.handle(event(NotificationType.BOOKING_CONFIRMED)));
            assertThatItKeepsWaiting(confirmation);

            try (PreparedStatement sent = cancellation.prepareStatement("""
                    INSERT INTO notification_log (id, message_id, booking_id, customer_id, type, channel, sent_at)
                    VALUES (gen_random_uuid(), gen_random_uuid(), ?, ?, 'BOOKING_CANCELLED', 'log', now())
                    """)) {
                sent.setObject(1, bookingId);
                sent.setObject(2, customerId);
                sent.executeUpdate();
            }
            cancellation.commit(); // releases the lock

            assertThat(confirmation.get(5, TimeUnit.SECONDS)).isEqualTo(Outcome.OUTDATED);
        }
        assertThat(sentTypes()).containsExactly("BOOKING_CANCELLED");
    }

    private static void assertThatItKeepsWaiting(Future<Outcome> handling) throws Exception {
        try {
            Outcome early = handling.get(500, TimeUnit.MILLISECONDS);
            throw new AssertionError("Expected the confirmation to wait for the lock, but it finished: " + early);
        } catch (TimeoutException expected) {
            // still waiting for the lock
        }
    }

    private BookingEventReceived event(NotificationType type) {
        return new BookingEventReceived(UUID.randomUUID(), type, bookingId, customerId, START, ZONE);
    }

    private List<String> sentTypes() {
        return jdbc.queryForList("SELECT type FROM notification_log WHERE booking_id = ?", String.class, bookingId);
    }
}
