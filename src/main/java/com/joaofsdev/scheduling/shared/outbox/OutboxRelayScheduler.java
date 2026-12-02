package com.joaofsdev.scheduling.shared.outbox;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanId;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceId;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Scope;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the relay on a fixed delay (the next run starts {@code interval} after the previous one ends,
 * so runs of one instance never overlap). A separate bean from {@link OutboxRelay} so the call goes
 * through the Spring proxy and {@code @Transactional} applies.
 *
 * <p>While a run publishes a full batch, more events are probably waiting, so it keeps going
 * instead of sleeping. Off in tests (slotguard.outbox.relay.enabled=false).
 *
 * <p>Tracing: polling is not traced, publishing is. Traced polls would add a trace every second,
 * mostly an empty SELECT, which hides the traces that matter and uses up the tracing quota. So each
 * run happens under a span context marked "not sampled" ({@link #notSampled()}): with the default
 * sampler (parentbased_always_on), the agent then records none of the JDBC spans under it. Each
 * event's {@code outbox.relay} span is still recorded, because its parent is the event's own trace,
 * not this context. The agent must not wrap this method in a span of its own, which is why
 * {@code OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED=false} is part of the runtime configuration.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "slotguard.outbox.relay.enabled", havingValue = "true")
class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final OutboxRelay relay;
    private final OutboxProperties properties;

    OutboxRelayScheduler(OutboxRelay relay, OutboxProperties properties) {
        this.relay = relay;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${slotguard.outbox.relay.interval}")
    void run() {
        try (Scope ignored = notSampled()) {
            int published;
            do {
                published = relay.publishPending();
            } while (published == properties.relay().batchSize());
        } catch (RuntimeException ex) {
            // Never let one failed run stop the schedule; the events stay pending for the next one.
            log.error("Outbox relay run failed", ex);
        }
    }

    /**
     * Makes a valid but not-sampled span context current. Its ids are random so that log lines of
     * different runs do not share a trace id (flags 00 in the log mark them as not recorded).
     */
    static Scope notSampled() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        SpanContext unsampled = SpanContext.create(
                TraceId.fromLongs(random.nextLong(), random.nextLong() | 1), // | 1: never the invalid all-zero id
                SpanId.fromLong(random.nextLong() | 1),
                TraceFlags.getDefault(), // not sampled
                TraceState.getDefault());
        return Span.wrap(unsampled).makeCurrent();
    }
}
