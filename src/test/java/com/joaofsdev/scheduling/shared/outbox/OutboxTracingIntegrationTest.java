package com.joaofsdev.scheduling.shared.outbox;

import static com.joaofsdev.scheduling.support.TestTokens.asCustomer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.joaofsdev.scheduling.support.IntegrationTest;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.DayOfWeek;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The trace survives the outbox: the relay publishes later, on another thread, yet its span is a
 * child of the span that created the booking. Checked with an in-memory OpenTelemetry SDK; in
 * production the agent adds the HTTP, JDBC and RabbitMQ spans around these two.
 */
class OutboxTracingIntegrationTest extends IntegrationTest {

    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z";

    @Autowired
    private OutboxRelay relay;

    private UUID providerId;
    private UUID offeringId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerId = given.customer("bob@example.com");
    }

    @AfterEach
    void restoreBroker() {
        broker.restore();
    }

    @Test
    void shouldSaveTheBookingSpanAsTheTraceparentOfItsEvent() throws Exception {
        String bookingId = idOf(book(customerId).andExpect(status().isCreated()));

        SpanData booking = onlySpanNamed("booking.create");
        assertThat(attribute(booking, "booking.id")).isEqualTo(bookingId);
        assertThat(attribute(booking, "provider.id")).isEqualTo(providerId.toString());
        assertThat(attribute(booking, "offering.id")).isEqualTo(offeringId.toString());
        assertThat(booking.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
        assertThat(jdbc.queryForObject("SELECT traceparent FROM outbox_event", String.class))
                .isEqualTo("00-%s-%s-01".formatted(booking.getTraceId(), booking.getSpanId()));
    }

    @Test
    void shouldPublishTheEventAsAChildOfTheBookingSpan() throws Exception {
        String bookingId = idOf(book(customerId));
        UUID eventId = jdbc.queryForObject("SELECT id FROM outbox_event", UUID.class);

        relay.publishPending();

        SpanData booking = onlySpanNamed("booking.create");
        SpanData publication = onlySpanNamed("outbox.relay");
        assertThat(publication.getTraceId()).isEqualTo(booking.getTraceId());
        assertThat(publication.getParentSpanId()).isEqualTo(booking.getSpanId());
        assertThat(attribute(publication, "outbox.event.id")).isEqualTo(eventId.toString());
        assertThat(attribute(publication, "outbox.event.type")).isEqualTo("booking.confirmed");
        assertThat(attribute(publication, "outbox.aggregate.id")).isEqualTo(bookingId);
        assertThat(publication.getAttributes().get(AttributeKey.longKey("outbox.attempt"))).isEqualTo(1L);
        assertThat(publication.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "not-a-traceparent")
    void shouldStartANewTraceWhenTheStoredTraceparentIsMissingOrBroken(String stored) throws Exception {
        book(customerId);
        jdbc.update("UPDATE outbox_event SET traceparent = ?", stored);

        assertThat(relay.publishPending()).isEqualTo(1);

        SpanData publication = onlySpanNamed("outbox.relay");
        assertThat(publication.getParentSpanContext().isValid()).isFalse();
        assertThat(publication.getTraceId()).isNotEqualTo(onlySpanNamed("booking.create").getTraceId());
    }

    @Test
    void shouldMarkThePublicationAsFailedWhenTheBrokerIsDown() throws Exception {
        book(customerId);
        broker.cut();

        assertThat(relay.publishPending()).isZero();

        SpanData publication = onlySpanNamed("outbox.relay");
        assertThat(publication.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
        assertThat(publication.getParentSpanId()).isEqualTo(onlySpanNamed("booking.create").getSpanId());
    }

    /** A taken slot is a normal answer (409), searchable by its code, not an error of the system. */
    @Test
    void shouldRecordASlotConflictWithoutMarkingTheSpanAsAnError() throws Exception {
        book(customerId).andExpect(status().isCreated());
        spans.reset();

        book(given.customer("carol@example.com")).andExpect(status().isConflict());

        SpanData refused = onlySpanNamed("booking.create");
        assertThat(attribute(refused, "slotguard.problem")).isEqualTo("slot-already-taken");
        assertThat(refused.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
    }

    @Test
    void shouldKeepPersonalDataOutOfSpanAttributes() throws Exception {
        book(customerId);
        relay.publishPending();

        assertThat(spans.getFinishedSpanItems()).isNotEmpty().allSatisfy(span ->
                assertThat(span.getAttributes().asMap().values()).map(String::valueOf)
                        .noneMatch(value -> value.contains("@") || value.contains("bob")));
    }

    private SpanData onlySpanNamed(String name) {
        return spans.getFinishedSpanItems().stream()
                .filter(span -> span.getName().equals(name))
                .reduce((first, second) -> {
                    throw new AssertionError("More than one span named " + name);
                })
                .orElseThrow(() -> new AssertionError("No span named " + name + " in " + spans.getFinishedSpanItems()));
    }

    private static String attribute(SpanData span, String key) {
        return span.getAttributes().get(AttributeKey.stringKey(key));
    }

    private ResultActions book(UUID customer) throws Exception {
        return mockMvc.perform(post("/api/v1/bookings").with(asCustomer(customer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"offeringId": "%s", "startAt": "%s"}
                        """.formatted(offeringId, TUESDAY_10_00)));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
