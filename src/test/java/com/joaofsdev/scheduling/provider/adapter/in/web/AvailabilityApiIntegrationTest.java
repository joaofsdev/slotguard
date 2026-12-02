package com.joaofsdev.scheduling.provider.adapter.in.web;

import static com.joaofsdev.scheduling.support.TestTokens.asProvider;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class AvailabilityApiIntegrationTest extends IntegrationTest {

    private static final String AVAILABILITY = "/api/v1/providers/me/availability";

    private UUID providerId;

    @BeforeEach
    void createProvider() {
        providerId = given.provider("ana-personal");
    }

    @Test
    void shouldReplaceAvailabilityAndReturnItSorted() throws Exception {
        replace("""
                {"windows": [
                  {"dayOfWeek": "MONDAY", "start": "13:00", "end": "18:00"},
                  {"dayOfWeek": "MONDAY", "start": "09:00", "end": "12:00"}
                ]}
                """).andExpect(status().isOk());

        mockMvc.perform(get(AVAILABILITY).with(asProvider(providerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.windows", hasSize(2)))
                .andExpect(jsonPath("$.windows[0].start").value("09:00"))
                .andExpect(jsonPath("$.windows[1].start").value("13:00"));
    }

    /**
     * Regression test for Hibernate's flush order (inserts before deletes): replacing a window with
     * an overlapping one only works because the old rows are removed with a bulk delete first.
     */
    @Test
    void shouldReplaceWindowsWithOverlappingNewOnes() throws Exception {
        replace("""
                {"windows": [{"dayOfWeek": "MONDAY", "start": "09:00", "end": "12:00"}]}
                """).andExpect(status().isOk());

        replace("""
                {"windows": [{"dayOfWeek": "MONDAY", "start": "10:00", "end": "14:00"}]}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.windows", hasSize(1)))
                .andExpect(jsonPath("$.windows[0].start").value("10:00"));
    }

    @Test
    void shouldClearAvailabilityWithEmptyList() throws Exception {
        replace("""
                {"windows": [{"dayOfWeek": "MONDAY", "start": "09:00", "end": "12:00"}]}
                """);

        replace("""
                {"windows": []}
                """).andExpect(jsonPath("$.windows", hasSize(0)));
    }

    @Test
    void shouldReturn422WhenWindowsOverlap() throws Exception {
        replace("""
                {"windows": [
                  {"dayOfWeek": "MONDAY", "start": "09:00", "end": "12:00"},
                  {"dayOfWeek": "MONDAY", "start": "11:00", "end": "13:00"}
                ]}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:overlapping-availability"));
    }

    @Test
    void shouldReturn422WhenWindowEndsBeforeItStarts() throws Exception {
        replace("""
                {"windows": [{"dayOfWeek": "MONDAY", "start": "12:00", "end": "09:00"}]}
                """)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("urn:slotguard:problem:invalid-availability-window"));
    }

    @Test
    void shouldReturn400WhenDayIsMissing() throws Exception {
        replace("""
                {"windows": [{"start": "09:00", "end": "12:00"}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("windows[0].dayOfWeek"));
    }

    /**
     * Regression test: the window must be stored exactly as sent (09:00 stays 09:00), whatever the
     * JVM's default time zone. A Hibernate time-zone setting once shifted it by the JVM offset;
     * the API round trip hid it because reading shifted it back.
     */
    @Test
    void shouldStoreWindowTimesExactlyAsSent() throws Exception {
        replace("""
                {"windows": [{"dayOfWeek": "MONDAY", "start": "09:00", "end": "12:00"}]}
                """).andExpect(status().isOk());

        String stored = jdbc.queryForObject(
                "SELECT start_time::text || '-' || end_time::text FROM weekly_availability", String.class);
        assertThat(stored).isEqualTo("09:00:00-12:00:00");
    }

    /** The exclusion constraint is the real guarantee: it holds even if the domain check is bypassed. */
    @Test
    void databaseRejectsOverlappingWindowsWrittenDirectly() {
        String insert = """
                INSERT INTO weekly_availability (id, provider_id, day_of_week, start_time, end_time)
                VALUES (?, ?, 1, ?::time, ?::time)
                """;
        jdbc.update(insert, UUID.randomUUID(), providerId, "09:00", "12:00");

        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), providerId, "11:00", "13:00"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("weekly_availability_no_overlap");
    }

    private ResultActions replace(String body) throws Exception {
        return mockMvc.perform(put(AVAILABILITY).with(asProvider(providerId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
