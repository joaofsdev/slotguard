package com.joaofsdev.scheduling.notification;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.shared.outbox.OutboxRelay;
import com.joaofsdev.scheduling.support.Eventually;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * The reason for the outbox: a booking must not fail, nor its notification be lost, because the
 * message broker is down. The connection to RabbitMQ is cut through Toxiproxy (the broker itself
 * keeps running), a booking is made, and the connection comes back later.
 */
class BrokerOutageIntegrationTest extends IntegrationTest {

    @Autowired
    private OutboxRelay relay;

    @AfterEach
    void restoreBroker() {
        broker.restore();
    }

    @Test
    void shouldSaveTheBookingWhileTheBrokerIsDownAndNotifyOnceItIsBack() throws Exception {
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        UUID offeringId = given.offering(providerId, 60);
        UUID customerId = given.customer("bob@example.com");

        broker.cut();

        String body = mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"offeringId": "%s", "startAt": "2030-01-08T13:00:00Z"}
                                """.formatted(offeringId)))
                .andExpect(status().isCreated()) // the booking does not depend on the broker
                .andReturn().getResponse().getContentAsString();
        String bookingId = JsonPath.read(body, "$.id");

        assertThat(relay.publishPending()).isZero(); // cannot publish: the event stays pending
        Map<String, Object> pending = jdbc.queryForMap("SELECT published_at, attempts FROM outbox_event");
        assertThat(pending.get("published_at")).isNull();
        assertThat(pending).containsEntry("attempts", 1);

        broker.restore();

        // What the scheduled relay does in production: keep trying until the broker takes the event.
        Eventually.within(Duration.ofSeconds(30), () -> {
            relay.publishPending();
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM notification_log WHERE booking_id = ?::uuid", Integer.class, bookingId))
                    .isEqualTo(1);
        });
        assertThat(jdbc.queryForObject("SELECT published_at FROM outbox_event", Object.class)).isNotNull();
    }
}
