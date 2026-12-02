package com.joaofsdev.scheduling.provider.adapter.in.web;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static com.joaofsdev.scheduling.support.TestTokens.asProvider;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class OfferingApiIntegrationTest extends IntegrationTest {

    private static final String OFFERINGS = "/api/v1/providers/me/offerings";
    private static final String VALID_BODY = """
            {"name": "Personal training", "durationMinutes": 60, "price": 150}
            """;

    private UUID providerId;

    @BeforeEach
    void createProvider() {
        providerId = given.provider("ana-personal");
    }

    @Test
    void shouldCreateOfferingAndReturnItsLocation() throws Exception {
        String location = createOffering(providerId, VALID_BODY)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith(OFFERINGS + "/")))
                .andExpect(jsonPath("$.name").value("Personal training"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.price").value(150.00))
                .andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(location).with(asProvider(providerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Personal training"));
    }

    @Test
    void shouldListOnlyMyActiveOfferings() throws Exception {
        UUID otherProvider = given.provider("other");
        createOffering(providerId, VALID_BODY);
        createOffering(otherProvider, VALID_BODY);

        mockMvc.perform(get(OFFERINGS).with(asProvider(providerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void shouldUpdateOffering() throws Exception {
        String id = idOf(createOffering(providerId, VALID_BODY));

        mockMvc.perform(put(OFFERINGS + "/" + id).with(asProvider(providerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Long session", "durationMinutes": 90, "price": 200.50}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Long session"))
                .andExpect(jsonPath("$.durationMinutes").value(90))
                .andExpect(jsonPath("$.price").value(200.50));
    }

    @Test
    void shouldArchiveOfferingAndHideItAfterwards() throws Exception {
        String id = idOf(createOffering(providerId, VALID_BODY));

        mockMvc.perform(delete(OFFERINGS + "/" + id).with(asProvider(providerId)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get(OFFERINGS + "/" + id).with(asProvider(providerId)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(OFFERINGS).with(asProvider(providerId)))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void shouldReturn400WithFieldErrorsWhenBodyIsInvalid() throws Exception {
        createOffering(providerId, """
                {"name": "", "durationMinutes": 0, "price": -1}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:validation-error"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors", hasSize(3)));
    }

    @Test
    void shouldReturn422WhenDurationIsNotAMultipleOf15Minutes() throws Exception {
        createOffering(providerId, """
                {"name": "Pilates", "durationMinutes": 50, "price": 80}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-offering-duration"));
    }

    /** offering_duration_step_ck keeps the rule even for writes that skip the domain. */
    @Test
    void databaseRejectsDurationOffTheGridWrittenDirectly() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO offering (id, provider_id, name, duration_minutes, price, created_at)
                VALUES (?, ?, 'Pilates', 50, 80.00, now())
                """, UUID.randomUUID(), providerId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("offering_duration_step_ck");
    }

    @Test
    void shouldReturn400WhenJsonIsMalformed() throws Exception {
        createOffering(providerId, "{not json")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void shouldReturn404WhenOfferingBelongsToAnotherProvider() throws Exception {
        UUID otherProvider = given.provider("other");
        String othersOffering = idOf(createOffering(otherProvider, VALID_BODY));

        mockMvc.perform(put(OFFERINGS + "/" + othersOffering).with(asProvider(providerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:offering-not-found"));
    }

    @Test
    void shouldReturn404WhenProviderProfileDoesNotExist() throws Exception {
        createOffering(UUID.randomUUID(), VALID_BODY)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:provider-not-found"));
    }

    @Test
    void shouldReturn401WhenTokenIsMissing() throws Exception {
        mockMvc.perform(get(OFFERINGS))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:unauthorized"));
    }

    @Test
    void shouldReturn403WhenCustomerCallsProviderRoute() throws Exception {
        mockMvc.perform(get(OFFERINGS).with(asCustomer(UUID.randomUUID())))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:forbidden"));
    }

    private ResultActions createOffering(UUID provider, String body) throws Exception {
        return mockMvc.perform(post(OFFERINGS).with(asProvider(provider))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
