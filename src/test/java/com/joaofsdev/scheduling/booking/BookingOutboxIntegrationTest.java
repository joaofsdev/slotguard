package com.joaofsdev.scheduling.booking;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.shared.outbox.OutboxWriter;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;

/** The booking and its event are written in one transaction: both or neither. */
class BookingOutboxIntegrationTest extends IntegrationTest {

    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z";

    @Autowired
    private OutboxWriter outboxWriter;

    private UUID providerId;
    private UUID offeringId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerId = given.customer("bob@example.com");
    }

    @Test
    void shouldWriteAPendingConfirmedEventWithTheBooking() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00).andExpect(status().isCreated()));

        Map<String, Object> event = jdbc.queryForMap("""
                SELECT aggregate_type, aggregate_id::text, event_type, published_at, attempts,
                       payload->>'customerId' AS customer_id, payload->>'startAt' AS start_at,
                       payload->>'providerTimeZone' AS zone, payload::text AS payload
                FROM outbox_event
                """);
        assertThat(event).containsEntry("aggregate_type", "booking")
                .containsEntry("aggregate_id", bookingId)
                .containsEntry("event_type", "booking.confirmed")
                .containsEntry("attempts", 0)
                .containsEntry("customer_id", customerId.toString())
                .containsEntry("start_at", TUESDAY_10_00)
                .containsEntry("zone", "America/Sao_Paulo");
        assertThat(event.get("published_at")).isNull();
        // Ids and times only: no e-mail, no name.
        assertThat((String) event.get("payload")).doesNotContain("@", "bob");
    }

    @Test
    void shouldWriteNoEventWhenTheBookingIsRejected() throws Exception {
        book(customerId, TUESDAY_10_00).andExpect(status().isCreated());

        book(given.customer("carol@example.com"), TUESDAY_10_00).andExpect(status().isConflict());
        book(customerId, "2030-01-08T13:05:00Z").andExpect(status().isUnprocessableEntity());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event", Integer.class)).isEqualTo(1);
    }

    @Test
    void shouldWriteACancelledEventWhenTheBookingIsCancelled() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)))
                .andExpect(status().isOk());

        List<String> types = jdbc.queryForList(
                "SELECT event_type FROM outbox_event WHERE aggregate_id = ?::uuid ORDER BY event_type DESC",
                String.class, bookingId);
        assertThat(types).containsExactly("booking.confirmed", "booking.cancelled");
    }

    /** The writer refuses to run on its own: an event without the business change it announces makes no sense. */
    @Test
    void shouldRefuseToWriteAnEventOutsideATransaction() {
        assertThatThrownBy(() -> outboxWriter.append("booking", UUID.randomUUID(), "booking.confirmed", Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private ResultActions book(UUID customer, String startAt) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"offeringId": "%s", "startAt": "%s"}
                        """.formatted(offeringId, startAt)));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
