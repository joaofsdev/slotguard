package com.joaofsdev.scheduling.shared.outbox;

import com.joaofsdev.scheduling.shared.messaging.MessagingConfig;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes pending outbox events to RabbitMQ. One run:
 *
 * <ol>
 *   <li>Locks up to {@code batchSize} pending rows, oldest first, with
 *       {@code FOR UPDATE SKIP LOCKED}: rows another relay instance is publishing right now are
 *       skipped instead of waited for, so several instances share the work and never publish
 *       the same row at the same time.</li>
 *   <li>Publishes each one (message id = event id) and waits for the broker's confirm.</li>
 *   <li>Sets {@code published_at} only for events the broker acknowledged and could route. The rest
 *       stay pending and are tried again on the next run.</li>
 * </ol>
 *
 * <p>Delivery is at least once: if the process dies after the broker's ack but before the commit,
 * the event is published again by a later run. Consumers deduplicate on the message id.
 *
 * <p>Unlike the booking transaction, this one does talk to the network while holding row locks. That
 * is the point: the locks are what keep other instances off these rows while they are in flight.
 * The run is short (one batch, confirms bounded by {@code confirmTimeout}).
 *
 * <p>Tracing: each event gets an {@code outbox.relay} span whose parent is the trace saved with the
 * event ({@link TraceParent}), not the relay run. While the message is sent, that span is the
 * current one, so the agent's RabbitMQ instrumentation creates the publish span under it and puts
 * the trace in the message headers; the consumer continues the same trace. The span ends when the
 * broker's confirm arrives (or does not). If the run itself is traced, the span links back to it.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private static final AttributeKey<String> EVENT_ID = AttributeKey.stringKey("outbox.event.id");
    private static final AttributeKey<String> EVENT_TYPE = AttributeKey.stringKey("outbox.event.type");
    private static final AttributeKey<String> AGGREGATE_ID = AttributeKey.stringKey("outbox.aggregate.id");
    private static final AttributeKey<Long> ATTEMPT = AttributeKey.longKey("outbox.attempt");

    private final JdbcClient jdbc;
    private final RabbitTemplate rabbit;
    private final OutboxProperties.Relay properties;
    private final Clock clock;
    private final Tracer tracer;

    public OutboxRelay(JdbcClient jdbc, RabbitTemplate rabbit, OutboxProperties properties, Clock clock,
                       Tracer tracer) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.properties = properties.relay();
        this.clock = clock;
        this.tracer = tracer;
    }

    /** @return how many events the broker confirmed in this run */
    @Transactional
    public int publishPending() {
        List<PendingEvent> batch = lockPendingBatch();
        if (batch.isEmpty()) {
            return 0;
        }

        List<InFlight> sent = new ArrayList<>();
        for (PendingEvent event : batch) {
            CorrelationData confirmation = new CorrelationData(event.id().toString());
            Span span = startSpan(event);
            try (Scope ignored = span.makeCurrent()) {
                rabbit.send(MessagingConfig.EVENTS, event.eventType(), toMessage(event), confirmation);
            } catch (AmqpException ex) {
                endWithError(span, "broker unreachable", ex);
                // Broker unreachable: the remaining events would fail the same way. All stay pending.
                log.warn("Outbox relay could not reach the broker; {} events stay pending: {}",
                        batch.size() - sent.size(), ex.getMessage());
                break;
            }
            sent.add(new InFlight(event.id(), confirmation, span));
        }

        List<UUID> confirmed = sent.stream().filter(this::confirmedByBroker).map(InFlight::eventId).toList();
        sent.forEach(inFlight -> inFlight.span().end());
        recordAttempt(batch.stream().map(PendingEvent::id).toList());
        markPublished(confirmed);
        return confirmed.size();
    }

    private List<PendingEvent> lockPendingBatch() {
        return jdbc.sql("""
                        SELECT id, aggregate_id, event_type, payload::text AS payload, traceparent, attempts, created_at
                        FROM outbox_event
                        WHERE published_at IS NULL
                        ORDER BY created_at
                        LIMIT :batchSize
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("batchSize", properties.batchSize())
                .query((rs, rowNum) -> new PendingEvent(
                        rs.getObject("id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getString("traceparent"),
                        rs.getInt("attempts"),
                        rs.getObject("created_at", OffsetDateTime.class)))
                .list();
    }

    /** Child of the trace that wrote the event; linked to the relay run, if that run is traced. */
    private Span startSpan(PendingEvent event) {
        var builder = tracer.spanBuilder("outbox.relay")
                .setParent(TraceParent.toContext(event.traceparent()))
                .setAttribute(EVENT_ID, event.id().toString())
                .setAttribute(EVENT_TYPE, event.eventType())
                .setAttribute(AGGREGATE_ID, event.aggregateId().toString())
                .setAttribute(ATTEMPT, event.attempts() + 1L);
        if (Span.current().getSpanContext().isSampled()) {
            builder.addLink(Span.current().getSpanContext());
        }
        return builder.startSpan();
    }

    private static void endWithError(Span span, String description, Exception ex) {
        span.recordException(ex);
        span.setStatus(StatusCode.ERROR, description);
        span.end();
    }

    private Message toMessage(PendingEvent event) {
        MessageProperties props = new MessageProperties();
        props.setMessageId(event.id().toString()); // the consumer's deduplication key
        props.setType(event.eventType());
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT); // survives a broker restart (durable queue)
        props.setTimestamp(Date.from(event.createdAt().toInstant()));
        return new Message(event.payload().getBytes(StandardCharsets.UTF_8), props);
    }

    /**
     * Acked AND routed. With mandatory publishing, a message no queue is bound for comes back as
     * "returned" (before the ack); counting it as published would lose it, so it stays pending.
     */
    private boolean confirmedByBroker(InFlight inFlight) {
        try {
            CorrelationData.Confirm confirm = inFlight.confirmation().getFuture()
                    .get(properties.confirmTimeout().toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.isAck()) {
                log.warn("Broker refused outbox event {}: {}", inFlight.eventId(), confirm.getReason());
                inFlight.span().setStatus(StatusCode.ERROR, "nacked by the broker");
                return false;
            }
            if (inFlight.confirmation().getReturned() != null) {
                log.warn("Outbox event {} was not routed to any queue; it stays pending", inFlight.eventId());
                inFlight.span().setStatus(StatusCode.ERROR, "not routed to any queue");
                return false;
            }
            return true;
        } catch (TimeoutException | ExecutionException ex) {
            log.warn("No confirm for outbox event {}; it stays pending", inFlight.eventId());
            inFlight.span().setStatus(StatusCode.ERROR, "no confirm from the broker");
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void recordAttempt(List<UUID> ids) {
        jdbc.sql("UPDATE outbox_event SET attempts = attempts + 1 WHERE id IN (:ids)")
                .param("ids", ids)
                .update();
    }

    private void markPublished(List<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE outbox_event SET published_at = :now WHERE id IN (:ids)")
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("ids", ids)
                .update();
    }

    private record PendingEvent(UUID id, UUID aggregateId, String eventType, String payload, String traceparent,
                                int attempts, OffsetDateTime createdAt) {
    }

    private record InFlight(UUID eventId, CorrelationData confirmation, Span span) {
    }
}
