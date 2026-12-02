package com.joaofsdev.scheduling.shared.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes an event to the outbox, in the caller's transaction.
 *
 * <p>Propagation.MANDATORY makes "same transaction as the business change" a rule the code checks:
 * calling this without an open transaction fails instead of committing the event on its own.
 * Nothing is sent to RabbitMQ here; {@link OutboxRelay} does that after the commit.
 *
 * <p>The current trace is saved with the event ({@link TraceParent}), so the relay can publish it
 * as part of the same trace.
 */
@Component
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxWriter(JdbcClient jdbc, ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * @param eventType also the routing key, e.g. "booking.confirmed"
     * @param payload   serialized to JSON; must not contain personal data
     * @return the event id, which becomes the message id in RabbitMQ
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(String aggregateType, UUID aggregateId, String eventType, Object payload) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, payload, traceparent,
                                                  created_at)
                        VALUES (:id, :aggregateType, :aggregateId, :eventType, CAST(:payload AS jsonb), :traceparent,
                                :createdAt)
                        """)
                .param("id", id)
                .param("aggregateType", aggregateType)
                .param("aggregateId", aggregateId)
                .param("eventType", eventType)
                .param("payload", toJson(payload))
                .param("traceparent", TraceParent.current()) // null when no trace is active
                .param("createdAt", clock.instant().atOffset(ZoneOffset.UTC))
                .update();
        return id;
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Outbox payload cannot be serialized: " + payload.getClass(), ex);
        }
    }
}
