package com.joaofsdev.scheduling.shared.outbox;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.joaofsdev.scheduling.support.Eventually;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/**
 * The other tests call the relay themselves. This one turns the schedule on, as in production, and
 * checks that a booking reaches the consumer with nobody calling the relay. The different property
 * gives this class its own Spring context and containers, so its background relay cannot publish
 * events of other tests.
 */
@TestPropertySource(properties = {
        "slotguard.outbox.relay.enabled=true",
        "slotguard.outbox.relay.interval=1s" // same format as application.yml
})
class ScheduledRelayIntegrationTest extends IntegrationTest {

    @Test
    void shouldPublishPendingEventsOnItsOwn() throws Exception {
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        UUID offeringId = given.offering(providerId, 60);
        UUID customerId = given.customer("bob@example.com");

        mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"offeringId": "%s", "startAt": "2030-01-08T13:00:00Z"}
                                """.formatted(offeringId)))
                .andExpect(status().isCreated());

        Eventually.within(Duration.ofSeconds(15), () -> assertThat(
                jdbc.queryForObject("SELECT count(*) FROM notification_log", Integer.class)).isEqualTo(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE published_at IS NULL", Integer.class))
                .isZero();
    }
}
