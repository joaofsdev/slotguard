package com.joaofsdev.scheduling.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Swagger UI shows its sections in the order of the document's tags. A first-time visitor's path
 * (register, browse, book) comes first; the provider-only sections come last.
 */
class OpenApiTagsIntegrationTest extends IntegrationTest {

    @Test
    void shouldListTheVisitorsSectionsFirstEachWithADescription() throws Exception {
        String docs = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        List<String> names = new ArrayList<>();
        for (JsonNode tag : objectMapper.readTree(docs).path("tags")) {
            names.add(tag.path("name").asText());
            assertThat(tag.path("description").asText()).as("description of %s", tag.path("name")).isNotBlank();
        }

        assertThat(names).containsExactly(
                "Authentication",
                "Public catalogue",
                "Slots",
                "Bookings",
                "Provider offerings",
                "Provider availability");
    }
}
