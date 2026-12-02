package com.joaofsdev.scheduling;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.booking.application.port.out.BookingMetrics;
import com.joaofsdev.scheduling.shared.outbox.OutboxRelay;
import com.joaofsdev.scheduling.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The custom metrics: bookings created, slot conflicts (409) and pending outbox events. Counters
 * keep growing for the whole test run (one shared context), so the tests compare before and after.
 */
class MetricsIntegrationTest extends IntegrationTest {

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private BookingMetrics bookingMetrics;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private OutboxRelay relay;

    private UUID offeringId;

    @BeforeEach
    void setUp() {
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
    }

    @Test
    void shouldCountCreatedBookingsAndSlotConflicts() throws Exception {
        double created = counter("slotguard.bookings.confirmed");
        double conflicts = counter("slotguard.bookings.conflicts");

        book(given.customer("bob@example.com")).andExpect(status().isCreated());
        book(given.customer("carol@example.com")).andExpect(status().isConflict());

        assertThat(counter("slotguard.bookings.confirmed")).isEqualTo(created + 1);
        assertThat(counter("slotguard.bookings.conflicts")).isEqualTo(conflicts + 1);
    }

    /** A booking whose transaction does not commit does not exist, so it must not be counted. */
    @Test
    void shouldCountACreatedBookingOnlyWhenItsTransactionCommits() {
        double created = counter("slotguard.bookings.confirmed");

        transactions.executeWithoutResult(status -> {
            bookingMetrics.bookingCreated();
            status.setRollbackOnly();
        });
        assertThat(counter("slotguard.bookings.confirmed")).isEqualTo(created);

        transactions.executeWithoutResult(status -> bookingMetrics.bookingCreated());
        assertThat(counter("slotguard.bookings.confirmed")).isEqualTo(created + 1);
    }

    @Test
    void shouldReportHowManyOutboxEventsArePending() throws Exception {
        assertThat(pendingOutbox()).isZero();

        book(given.customer("bob@example.com")).andExpect(status().isCreated());
        assertThat(pendingOutbox()).isEqualTo(1);

        relay.publishPending();
        assertThat(pendingOutbox()).isZero();
    }

    @Test
    void shouldExposeTheMetricsToPrometheusWithoutAuthentication() throws Exception {
        HttpResponse<String> response;
        try (HttpClient http = HttpClient.newHttpClient()) {
            response = http.send(HttpRequest.newBuilder(URI.create(baseUrl() + "/actuator/prometheus")).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("slotguard_bookings_confirmed_total", "slotguard_bookings_conflicts_total",
                "slotguard_outbox_pending");
    }

    private double counter(String name) {
        return registry.get(name).counter().count();
    }

    private double pendingOutbox() {
        return registry.get("slotguard.outbox.pending").gauge().value();
    }

    private ResultActions book(UUID customerId) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customerId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"offeringId": "%s", "startAt": "2030-01-08T13:00:00Z"}
                        """.formatted(offeringId)));
    }
}
