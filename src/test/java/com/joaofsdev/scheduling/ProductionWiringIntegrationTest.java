package com.joaofsdev.scheduling;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.support.Eventually;
import com.joaofsdev.scheduling.support.FakeResendApi;
import com.joaofsdev.scheduling.support.FakeResendApi.ReceivedEmail;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * The other integration tests switch off two things production has on: the scheduled relay (they
 * call it themselves) and the real e-mail sender (they use the logging one). This class turns both
 * on, with the Resend sender pointed at a local fake of Resend's API, and checks that a booking
 * becomes an e-mail request with nobody calling anything by hand.
 *
 * <p>The different properties give this class its own Spring context and containers, so its
 * background relay cannot publish events of other tests.
 */
@TestPropertySource(properties = {
        "slotguard.outbox.relay.enabled=true",
        "slotguard.outbox.relay.interval=1s", // same format as application.yml
        "slotguard.notification.sender=resend",
        "slotguard.notification.resend.api-key=test-key"
})
class ProductionWiringIntegrationTest extends IntegrationTest {

    private static final Duration ASYNC = Duration.ofSeconds(15);
    private static final FakeResendApi RESEND = FakeResendApi.start();

    @DynamicPropertySource
    static void pointResendAtTheFake(DynamicPropertyRegistry registry) {
        registry.add("slotguard.notification.resend.base-url", RESEND::baseUrl);
    }

    @AfterAll
    static void stopFakeResend() {
        RESEND.stop();
    }

    private UUID offeringId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        RESEND.reset();
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerId = given.customer("bob@example.com");
    }

    @Test
    void shouldPublishPendingEventsOnItsOwn() throws Exception {
        book();

        Eventually.within(ASYNC, () -> assertThat(
                jdbc.queryForObject("SELECT count(*) FROM notification_log", Integer.class)).isEqualTo(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE published_at IS NULL", Integer.class))
                .isZero();
    }

    @Test
    void shouldSendTheConfirmationThroughResendWithTheMessageIdAsIdempotencyKey() throws Exception {
        String bookingId = book();

        Eventually.within(ASYNC, () -> assertThat(RESEND.received()).hasSize(1));
        UUID eventId = jdbc.queryForObject("SELECT id FROM outbox_event WHERE aggregate_id = ?::uuid", UUID.class,
                bookingId);
        ReceivedEmail email = RESEND.received().getFirst();
        assertThat(email.authorization()).isEqualTo("Bearer test-key");
        assertThat(email.idempotencyKey()).isEqualTo(eventId.toString());
        assertThat(email.body()).contains("\"to\":[\"bob@example.com\"]", "Your booking is confirmed", bookingId);

        Eventually.within(ASYNC, () -> assertThat(jdbc.queryForMap(
                "SELECT channel, message_id FROM notification_log WHERE booking_id = ?::uuid", bookingId))
                .isEqualTo(Map.of("channel", "email", "message_id", eventId)));
    }

    private String book() throws Exception {
        String body = mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customerId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"offeringId": "%s", "startAt": "2030-01-08T13:00:00Z"}
                                """.formatted(offeringId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
