package com.joaofsdev.scheduling.notification;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.notification.adapter.in.messaging.NotificationQueues;
import com.joaofsdev.scheduling.shared.messaging.MessagingConfig;
import com.joaofsdev.scheduling.shared.outbox.OutboxRelay;
import com.joaofsdev.scheduling.support.Eventually;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * The whole path with a real PostgreSQL and a real RabbitMQ:
 * POST /bookings → outbox row → relay → exchange → queue → idempotent consumer → notification.
 */
class NotificationFlowIntegrationTest extends IntegrationTest {

    private static final Duration ASYNC = Duration.ofSeconds(15);

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private RabbitTemplate rabbit;

    private UUID offeringId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerId = given.customer("bob@example.com");
    }

    @Test
    void shouldNotifyTheCustomerOnceTheRelayPublishesTheBookingEvent() throws Exception {
        String bookingId = book(customerId, "2030-01-08T13:00:00Z");
        UUID eventId = outboxEventOf(bookingId, "booking.confirmed");

        assertThat(relay.publishPending()).isEqualTo(1);

        Eventually.within(ASYNC, () -> assertThat(notificationsFor(bookingId)).isEqualTo(1));
        Map<String, Object> sent = jdbc.queryForMap(
                "SELECT message_id, customer_id, type, channel FROM notification_log WHERE booking_id = ?::uuid", bookingId);
        assertThat(sent).containsEntry("message_id", eventId)
                .containsEntry("customer_id", customerId)
                .containsEntry("type", "BOOKING_CONFIRMED")
                .containsEntry("channel", "log");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_message WHERE message_id = ?", Integer.class,
                eventId)).isEqualTo(1);
        Map<String, Object> outbox = jdbc.queryForMap(
                "SELECT published_at, attempts FROM outbox_event WHERE id = ?", eventId);
        assertThat(outbox.get("published_at")).isNotNull();
        assertThat(outbox).containsEntry("attempts", 1);
        // Nothing left to publish: a second run does nothing.
        assertThat(relay.publishPending()).isZero();
    }

    @Test
    void shouldNotifyTheCustomerWhenTheBookingIsCancelled() throws Exception {
        String bookingId = book(customerId, "2030-01-08T13:00:00Z");
        mockMvc.perform(post("/api/v1/bookings/{id}/cancel", bookingId).with(asCustomer(customerId)))
                .andExpect(status().isOk());

        relay.publishPending();

        Eventually.within(ASYNC, () -> assertThat(jdbc.queryForList(
                "SELECT type FROM notification_log WHERE booking_id = ?::uuid ORDER BY type", String.class, bookingId))
                .containsExactly("BOOKING_CANCELLED", "BOOKING_CONFIRMED"));
    }

    /**
     * At-least-once delivery means the same message can arrive twice (relay crash after the broker's
     * ack, consumer crash before its ack). Here it is sent twice on purpose, followed by a third,
     * different message. The queue has a single consumer that handles messages in order, so once the
     * third one is processed, both copies of the first have been too.
     */
    @Test
    void shouldNotifyOnceWhenTheSameMessageIsDeliveredTwice() throws Exception {
        String duplicated = book(customerId, "2030-01-08T13:00:00Z");
        String marker = book(given.customer("carol@example.com"), "2030-01-08T15:00:00Z");
        UUID duplicatedEvent = outboxEventOf(duplicated, "booking.confirmed");

        deliver(duplicatedEvent);
        deliver(duplicatedEvent);
        deliver(outboxEventOf(marker, "booking.confirmed"));

        Eventually.within(ASYNC, () -> assertThat(notificationsFor(marker)).isEqualTo(1));
        assertThat(notificationsFor(duplicated)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_message", Integer.class)).isEqualTo(2);
    }

    /**
     * A message whose handling always fails (here: its customer does not exist) is tried 4 times
     * and then rejected into the dead letter queue, instead of blocking the queue or being lost.
     * Its failed attempts leave no trace: processed_message was rolled back each time.
     */
    @Test
    void shouldMoveAMessageThatKeepsFailingToTheDeadLetterQueue() throws Exception {
        UUID messageId = UUID.randomUUID();
        String payload = """
                {"bookingId": "%s", "customerId": "%s", "startAt": "2030-01-08T13:00:00Z",
                 "providerTimeZone": "America/Sao_Paulo"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        rabbit.send(MessagingConfig.EVENTS, "booking.confirmed", message(messageId, "booking.confirmed", payload));

        Message dead = rabbit.receive(NotificationQueues.BOOKING_EVENTS_DLQ, ASYNC.toMillis());
        assertThat(dead).isNotNull();
        assertThat(dead.getMessageProperties().getMessageId()).isEqualTo(messageId.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_message", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_log", Integer.class)).isZero();
    }

    /** Sends an outbox event to the exchange exactly as the relay does, without marking it published. */
    private void deliver(UUID eventId) {
        Map<String, Object> event = jdbc.queryForMap(
                "SELECT event_type, payload::text AS payload FROM outbox_event WHERE id = ?", eventId);
        String type = (String) event.get("event_type");
        rabbit.send(MessagingConfig.EVENTS, type, message(eventId, type, (String) event.get("payload")));
    }

    private static Message message(UUID id, String type, String json) {
        MessageProperties props = new MessageProperties();
        props.setMessageId(id.toString());
        props.setType(type);
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        return new Message(json.getBytes(StandardCharsets.UTF_8), props);
    }

    private String book(UUID customer, String startAt) throws Exception {
        String body = mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"offeringId": "%s", "startAt": "%s"}
                                """.formatted(offeringId, startAt)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private UUID outboxEventOf(String bookingId, String eventType) {
        return jdbc.queryForObject("SELECT id FROM outbox_event WHERE aggregate_id = ?::uuid AND event_type = ?",
                UUID.class, bookingId, eventType);
    }

    private int notificationsFor(String bookingId) {
        return jdbc.queryForObject("SELECT count(*) FROM notification_log WHERE booking_id = ?::uuid",
                Integer.class, bookingId);
    }
}
