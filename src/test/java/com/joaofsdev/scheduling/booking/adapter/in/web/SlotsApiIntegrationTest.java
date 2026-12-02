package com.joaofsdev.scheduling.booking.adapter.in.web;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

/** Provider works Tuesdays 09:00-11:00 in America/Sao_Paulo (UTC-3); offering lasts 60 minutes. */
class SlotsApiIntegrationTest extends IntegrationTest {

    private static final String TUESDAY = "2030-01-08";

    private UUID providerId;
    private UUID offeringId;

    @BeforeEach
    void setUp() {
        providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "11:00");
        offeringId = given.offering(providerId, 60);
    }

    @Test
    void shouldListFreeSlotsPubliclyWithLocalTimes() throws Exception {
        slots("ana-personal", offeringId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.timeZone").value("America/Sao_Paulo"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                // 09:00, 09:15, 09:30, 09:45, 10:00 (10:15 would end after 11:00)
                .andExpect(jsonPath("$.slots.length()").value(5))
                .andExpect(jsonPath("$.slots[0].startAt").value("2030-01-08T12:00:00Z"))
                .andExpect(jsonPath("$.slots[0].localStart").value("09:00"))
                .andExpect(jsonPath("$.slots[4].localStart").value("10:00"));
    }

    @Test
    void shouldExcludeSlotsOverlappingAConfirmedBooking() throws Exception {
        UUID customer = given.customer("bob@example.com");
        book(customer, "2030-01-08T12:00:00Z"); // 09:00-10:00 local

        // 09:15, 09:30 and 09:45 would overlap it; 10:00-11:00 starts exactly when it ends.
        slots("ana-personal", offeringId)
                .andExpect(jsonPath("$.slots.length()").value(1))
                .andExpect(jsonPath("$.slots[0].localStart").value("10:00"));
    }

    @Test
    void shouldOfferTheSlotAgainAfterCancellation() throws Exception {
        UUID customer = given.customer("bob@example.com");
        String bookingId = JsonPath.read(
                book(customer, "2030-01-08T12:00:00Z").andReturn().getResponse().getContentAsString(), "$.id");
        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customer)));

        slots("ana-personal", offeringId).andExpect(jsonPath("$.slots.length()").value(5));
    }

    @Test
    void shouldNotOfferSlotsThatAlreadyStarted() throws Exception {
        clock.setInstant(Instant.parse("2030-01-08T12:20:00Z")); // 09:20 local

        slots("ana-personal", offeringId)
                .andExpect(jsonPath("$.slots[0].localStart").value("09:30"))
                .andExpect(jsonPath("$.slots.length()").value(3));
    }

    @Test
    void shouldReturn404ForUnknownProvider() throws Exception {
        slots("nobody", offeringId)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:provider-not-found"));
    }

    @Test
    void shouldReturn404WhenOfferingBelongsToAnotherProvider() throws Exception {
        UUID otherProvider = given.provider("other");
        UUID othersOffering = given.offering(otherProvider, 60);

        slots("ana-personal", othersOffering).andExpect(status().isNotFound());
    }

    @Test
    void shouldReturn400WhenDateIsMalformed() throws Exception {
        mockMvc.perform(get("/api/v1/providers/ana-personal/slots")
                        .param("offeringId", offeringId.toString()).param("date", "08/01/2030"))
                .andExpect(status().isBadRequest());
    }

    /**
     * New York, Sundays 00:00-04:00, 60-minute offering. 2026-03-08: 02:00 EST jumps to 03:00 EDT, so
     * the window lasts 3 real hours and no slot starts at a local 02:xx.
     */
    @Test
    void shouldListSlotsOnTheDayClocksSpringForward() throws Exception {
        UUID nycOffering = newYorkProviderWorkingSundayNights();

        slotsOn("nyc-coach", nycOffering, "2026-03-08")
                .andExpect(status().isOk())
                // 00:00 to 01:45 EST (8 starts) and 03:00 EDT, the last one that ends by 04:00 EDT.
                .andExpect(jsonPath("$.slots.length()").value(9))
                .andExpect(jsonPath("$.slots[7].localStart").value("01:45"))
                .andExpect(jsonPath("$.slots[7].startAt").value("2026-03-08T06:45:00Z"))
                .andExpect(jsonPath("$.slots[7].endAt").value("2026-03-08T07:45:00Z"))
                .andExpect(jsonPath("$.slots[8].localStart").value("03:00"))
                .andExpect(jsonPath("$.slots[8].startAt").value("2026-03-08T07:00:00Z"));
    }

    /**
     * 2026-11-01: 02:00 EDT goes back to 01:00 EST, so the window lasts 5 real hours and 01:00 local is
     * offered twice, at two different instants. startAt tells them apart, and both can be booked.
     */
    @Test
    void shouldListAndBookTheRepeatedHourOnTheDayClocksFallBack() throws Exception {
        UUID nycOffering = newYorkProviderWorkingSundayNights();

        slotsOn("nyc-coach", nycOffering, "2026-11-01")
                .andExpect(status().isOk())
                // Every 15 real minutes from 04:00Z (00:00 EDT) to 08:00Z (03:00 EST): 17 starts.
                .andExpect(jsonPath("$.slots.length()").value(17))
                .andExpect(jsonPath("$.slots[4].localStart").value("01:00"))
                .andExpect(jsonPath("$.slots[4].startAt").value("2026-11-01T05:00:00Z"))
                .andExpect(jsonPath("$.slots[8].localStart").value("01:00"))
                .andExpect(jsonPath("$.slots[8].startAt").value("2026-11-01T06:00:00Z"))
                .andExpect(jsonPath("$.slots[16].startAt").value("2026-11-01T08:00:00Z"));

        UUID customer = given.customer("bob@example.com");
        mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"offeringId": "%s", "startAt": "2026-11-01T01:00:00-05:00"}
                                """.formatted(nycOffering)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startAt").value("2026-11-01T06:00:00Z"));
    }

    private UUID newYorkProviderWorkingSundayNights() {
        clock.setInstant(Instant.parse("2026-03-01T00:00:00Z")); // both DST changes are in the future
        UUID nycProvider = given.provider("nyc-coach", "America/New_York");
        given.availability(nycProvider, DayOfWeek.SUNDAY, "00:00", "04:00");
        return given.offering(nycProvider, 60);
    }

    private ResultActions slotsOn(String slug, UUID offering, String date) throws Exception {
        return mockMvc.perform(get("/api/v1/providers/{slug}/slots", slug)
                .param("offeringId", offering.toString())
                .param("date", date));
    }

    private ResultActions slots(String slug, UUID offering) throws Exception {
        return mockMvc.perform(get("/api/v1/providers/{slug}/slots", slug)
                .param("offeringId", offering.toString())
                .param("date", TUESDAY));
    }

    private ResultActions book(UUID customer, String startAt) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"offeringId": "%s", "startAt": "%s"}
                        """.formatted(offeringId, startAt)))
                .andExpect(status().isCreated());
    }
}
