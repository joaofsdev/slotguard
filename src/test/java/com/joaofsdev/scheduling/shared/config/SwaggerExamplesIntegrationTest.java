package com.joaofsdev.scheduling.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.joaofsdev.scheduling.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Swagger's "Try it out" pre-fills each request with its documented examples. This test books an
 * appointment using only those examples, read from /v3/api-docs, so an example that breaks a rule
 * (a duration that is not a multiple of 15, a start off the grid or outside the window) fails here
 * instead of in front of a reviewer. The test clock is Monday 2030-01-07 12:00 UTC.
 */
class SwaggerExamplesIntegrationTest extends IntegrationTest {

    private JsonNode schemas;

    @BeforeEach
    void readApiDocs() throws Exception {
        String docs = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        schemas = objectMapper.readTree(docs).path("components").path("schemas");
    }

    @Test
    void shouldBookUsingOnlyTheDocumentedExamples() throws Exception {
        // Provider: register, log in, set the availability, create the offering.
        call(post("/api/v1/auth/register"), example("RegisterRequest").put("role", "PROVIDER"), null, 201);
        String providerToken = login(example("LoginRequest"));
        ObjectNode availability = objectMapper.createObjectNode();
        availability.putArray("windows").add(example("AvailabilityWindowDto"));
        call(put("/api/v1/providers/me/availability"), availability, providerToken, 200);
        JsonNode offering = call(post("/api/v1/providers/me/offerings"), example("OfferingRequest"), providerToken, 201);

        // Customer: the same register example, as a customer with another e-mail.
        ObjectNode customer = example("RegisterRequest").put("role", "CUSTOMER").put("email", "bob@example.com");
        call(post("/api/v1/auth/register"), customer, null, 201);
        String customerToken = login(example("LoginRequest").put("email", "bob@example.com"));

        ObjectNode booking = example("BookingRequest").put("offeringId", offering.path("id").asText());
        JsonNode booked = call(post("/api/v1/bookings"), booking, customerToken, 201);

        assertThat(booked.path("status").asText()).isEqualTo("CONFIRMED");
    }

    /** A request body made of every property's example in the named schema. */
    private ObjectNode example(String schema) {
        ObjectNode body = objectMapper.createObjectNode();
        schemas.path(schema).path("properties").properties().forEach(property -> {
            if (property.getValue().has("example")) {
                body.set(property.getKey(), property.getValue().get("example"));
            }
        });
        return body;
    }

    private String login(ObjectNode credentials) throws Exception {
        return call(post("/api/v1/auth/login"), credentials, null, 200).path("accessToken").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder request, JsonNode body, String token, int expectedStatus)
            throws Exception {
        request.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        String response = mockMvc.perform(request).andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        return response.isEmpty() ? objectMapper.nullNode() : objectMapper.readTree(response);
    }
}
