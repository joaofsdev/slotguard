package com.joaofsdev.scheduling.booking.adapter.in.web;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static com.joaofsdev.scheduling.support.TestTokens.asProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The clock is Monday 2030-01-07 12:00 UTC. The provider works Tuesdays 09:00-18:00 in
 * America/Sao_Paulo (UTC-3), so Tuesday 10:00 local is 13:00 UTC.
 */
class BookingApiIntegrationTest extends IntegrationTest {

    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z";
    private static final String TUESDAY_10_30 = "2030-01-08T13:30:00Z";
    private static final String TUESDAY_11_00 = "2030-01-08T14:00:00Z";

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
    void shouldBookAndComputeEndFromOfferingDuration() throws Exception {
        book(customerId, TUESDAY_10_00)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.startAt").value(TUESDAY_10_00))
                .andExpect(jsonPath("$.endAt").value(TUESDAY_11_00))
                .andExpect(jsonPath("$.providerId").value(providerId.toString()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()));
    }

    @Test
    void shouldReturnLocationThatServesTheNewBooking() throws Exception {
        String location = book(customerId, TUESDAY_10_00)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/v1/bookings/")))
                .andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(location).with(asCustomer(customerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startAt").value(TUESDAY_10_00))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void shouldLetTheProviderOfTheBookingGetIt() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));

        mockMvc.perform(get("/api/v1/bookings/{id}", bookingId).with(asProvider(providerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId));
    }

    /** Same answer for "not yours" and "does not exist": the id is never confirmed to exist. */
    @Test
    void shouldReturn404WhenGettingSomeoneElsesOrAMissingBooking() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));
        UUID stranger = given.customer("mallory@example.com");
        UUID otherProvider = given.provider("other-provider");

        mockMvc.perform(get("/api/v1/bookings/{id}", bookingId).with(asCustomer(stranger)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:booking-not-found"));
        mockMvc.perform(get("/api/v1/bookings/{id}", bookingId).with(asProvider(otherProvider)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/bookings/{id}", UUID.randomUUID()).with(asCustomer(customerId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:booking-not-found"));
    }

    @Test
    void shouldReturn401WhenGettingABookingWithoutToken() throws Exception {
        mockMvc.perform(get("/api/v1/bookings/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAcceptStartWithOffsetAsTheSameInstant() throws Exception {
        book(customerId, "2030-01-08T10:00:00-03:00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startAt").value(TUESDAY_10_00));
    }

    /** Overlap, not only equal starts: 10:00-11:00 and 10:30-11:30 cannot both be confirmed. */
    @Test
    void shouldReturn409WhenTimeOverlapsAnotherBooking() throws Exception {
        book(customerId, TUESDAY_10_00).andExpect(status().isCreated());

        book(given.customer("carol@example.com"), TUESDAY_10_30)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:slot-already-taken"));
    }

    @Test
    void shouldAllowBackToBackBookings() throws Exception {
        book(customerId, TUESDAY_10_00).andExpect(status().isCreated());

        book(given.customer("carol@example.com"), TUESDAY_11_00).andExpect(status().isCreated());
    }

    @Test
    void shouldFreeTheSlotWhenBookingIsCancelled() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00).andExpect(status().isCreated()));

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        book(given.customer("carol@example.com"), TUESDAY_10_00).andExpect(status().isCreated());
    }

    @Test
    void shouldReturn422WhenStartIsInThePast() throws Exception {
        clock.setInstant(Instant.parse(TUESDAY_10_00).plusSeconds(1));

        book(customerId, TUESDAY_10_00)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:start-in-the-past"));
    }

    @Test
    void shouldReturn422WhenOutsideAvailability() throws Exception {
        book(customerId, "2030-01-09T13:00:00Z") // Wednesday: no window
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:outside-availability"));
    }

    @Test
    void shouldReturn422WhenStartIsOffTheGrid() throws Exception {
        book(customerId, "2030-01-08T13:05:00Z") // 10:05 local: not a 15-minute step
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:outside-availability"));
    }

    @Test
    void shouldReturn422WhenBookingWouldEndAfterTheWindow() throws Exception {
        book(customerId, "2030-01-08T20:30:00Z") // 17:30 local + 60 min = 18:30, window ends 18:00
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void shouldReturn404WhenOfferingIsArchived() throws Exception {
        jdbc.update("UPDATE offering SET archived_at = now() WHERE id = ?", offeringId);

        book(customerId, TUESDAY_10_00)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:offering-not-found"));
    }

    @Test
    void shouldReturn400WhenStartIsMissing() throws Exception {
        mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offeringId\": \"" + offeringId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("startAt"));
    }

    @Test
    void shouldReturn401WithoutTokenAnd403ForProviderRole() throws Exception {
        mockMvc.perform(post("/api/v1/bookings").contentType(MediaType.APPLICATION_JSON).content(body(TUESDAY_10_00)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/bookings").with(asProvider(providerId))
                        .contentType(MediaType.APPLICATION_JSON).content(body(TUESDAY_10_00)))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldLetTheProviderCancelTheirBooking() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asProvider(providerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void shouldReturn404WhenSomeoneElseTriesToCancel() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));
        UUID stranger = given.customer("mallory@example.com");

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(stranger)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:booking-not-found"));
    }

    @Test
    void shouldReturn409WhenCancellingTwice() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));
        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)));

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:booking-already-cancelled"));
    }

    @Test
    void shouldReturn409WhenCancellingABookingThatHasStarted() throws Exception {
        String bookingId = idOf(book(customerId, TUESDAY_10_00));
        clock.setInstant(Instant.parse(TUESDAY_10_00));

        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:booking-already-started"));
    }

    @Test
    void shouldListProviderBookingsInRangeWithPagination() throws Exception {
        book(customerId, TUESDAY_10_00);
        book(given.customer("carol@example.com"), TUESDAY_11_00);
        book(given.customer("dave@example.com"), "2030-01-08T15:00:00Z");

        mockMvc.perform(get("/api/v1/providers/me/bookings").with(asProvider(providerId))
                        .param("from", "2030-01-08T00:00:00Z").param("to", "2030-01-09T00:00:00Z")
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].startAt").value(TUESDAY_10_00))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void shouldListCustomerBookingsNewestFirst() throws Exception {
        book(customerId, TUESDAY_10_00);
        book(customerId, "2030-01-08T15:00:00Z");

        mockMvc.perform(get("/api/v1/customers/me/bookings").with(asCustomer(customerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].startAt").value("2030-01-08T15:00:00Z"));
    }

    @Test
    void shouldReturn422WhenRangeIsInverted() throws Exception {
        mockMvc.perform(get("/api/v1/providers/me/bookings").with(asProvider(providerId))
                        .param("from", "2030-01-09T00:00:00Z").param("to", "2030-01-08T00:00:00Z"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-time-range"));
    }

    @Test
    void shouldReturn400WhenPageSizeIsTooLarge() throws Exception {
        mockMvc.perform(get("/api/v1/customers/me/bookings").with(asCustomer(customerId)).param("size", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void shouldStoreExactlyOneConfirmedRowPerSuccessfulBooking() throws Exception {
        book(customerId, TUESDAY_10_00);
        book(given.customer("carol@example.com"), TUESDAY_10_00);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking WHERE status = 'CONFIRMED'", Integer.class))
                .isEqualTo(1);
    }

    private ResultActions book(UUID customer, String startAt) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(startAt)));
    }

    private String body(String startAt) {
        return """
                {"offeringId": "%s", "startAt": "%s"}
                """.formatted(offeringId, startAt);
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
