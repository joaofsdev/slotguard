package com.joaofsdev.scheduling.shared.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.junit.jupiter.api.Test;

/**
 * The relay's polls run under a not-sampled context so the agent's JDBC spans are dropped. Checked
 * with an SDK using the default sampler, the same one the agent uses (parentbased_always_on).
 */
class OutboxRelaySchedulerTest {

    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private final Tracer tracer = SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build()
            .get("test");

    @Test
    void shouldDropSpansStartedDuringAPoll() {
        try (Scope ignored = OutboxRelayScheduler.notSampled()) {
            SpanContext poll = Span.current().getSpanContext();
            assertThat(poll.isValid()).isTrue();
            assertThat(poll.isSampled()).isFalse();

            tracer.spanBuilder("SELECT outbox_event").startSpan().end(); // what the agent would create
        }

        assertThat(exporter.getFinishedSpanItems()).isEmpty();
    }

    @Test
    void shouldStillRecordASpanWhoseParentIsTheEventsOwnTrace() {
        try (Scope ignored = OutboxRelayScheduler.notSampled()) {
            tracer.spanBuilder("outbox.relay")
                    .setParent(TraceParent.toContext("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"))
                    .startSpan().end();
        }

        assertThat(exporter.getFinishedSpanItems()).singleElement()
                .satisfies(span -> assertThat(span.getTraceId()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736"));
    }

    @Test
    void shouldUseADifferentTraceIdForEachPoll() {
        String first;
        try (Scope ignored = OutboxRelayScheduler.notSampled()) {
            first = Span.current().getSpanContext().getTraceId();
        }
        try (Scope ignored = OutboxRelayScheduler.notSampled()) {
            assertThat(Span.current().getSpanContext().getTraceId()).isNotEqualTo(first);
        }
    }
}
