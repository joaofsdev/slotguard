package com.joaofsdev.scheduling.provider.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.IntegrationTest;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** GET /api/v1/providers/{slug}/offerings: the public catalogue, no token. */
class PublicOfferingsApiIntegrationTest extends IntegrationTest {

    private UUID providerId;

    @BeforeEach
    void setUp() {
        providerId = given.provider("demo-barber");
    }

    @Test
    void shouldListActiveOfferingsByNameWithoutAToken() throws Exception {
        UUID shave = given.offering(providerId, "Shave", 15);
        UUID beard = given.offering(providerId, "beard trim", 30);
        UUID haircut = given.offering(providerId, "Haircut", 30);

        offeringsOf("demo-barber")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                // Alphabetical, ignoring case.
                .andExpect(jsonPath("$[0].id").value(beard.toString()))
                .andExpect(jsonPath("$[1].id").value(haircut.toString()))
                .andExpect(jsonPath("$[1].name").value("Haircut"))
                .andExpect(jsonPath("$[1].durationMinutes").value(30))
                .andExpect(jsonPath("$[1].price").value(100.00))
                .andExpect(jsonPath("$[2].id").value(shave.toString()));
    }

    @Test
    void shouldExposeOnlyIdNameDurationAndPrice() throws Exception {
        given.offering(providerId, "Haircut", 30);

        offeringsOf("demo-barber")
                .andExpect(jsonPath("$[0].length()").value(4))
                .andExpect(jsonPath("$[0].providerId").doesNotExist())
                .andExpect(jsonPath("$[0].archivedAt").doesNotExist());
    }

    @Test
    void shouldLeaveArchivedOfferingsOut() throws Exception {
        given.offering(providerId, "Haircut", 30);
        UUID archived = given.offering(providerId, "Old service", 60);
        jdbc.update("UPDATE offering SET archived_at = ? WHERE id = ?", Timestamp.from(clock.instant()), archived);

        offeringsOf("demo-barber")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Haircut"));
    }

    @Test
    void shouldNotListAnotherProvidersOfferings() throws Exception {
        UUID other = given.provider("other-barber");
        given.offering(other, "Haircut", 30);

        offeringsOf("demo-barber")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void shouldReturn404ForUnknownProvider() throws Exception {
        offeringsOf("nobody")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:provider-not-found"));
    }

    @Test
    void shouldStillRequireTheProviderRoleForMyOfferings() throws Exception {
        // "me" is not a slug: /providers/me/offerings stays the provider's private list.
        mockMvc.perform(get("/api/v1/providers/me/offerings")).andExpect(status().isUnauthorized());
    }

    private ResultActions offeringsOf(String slug) throws Exception {
        return mockMvc.perform(get("/api/v1/providers/{slug}/offerings", slug));
    }
}
