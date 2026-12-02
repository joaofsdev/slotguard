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
