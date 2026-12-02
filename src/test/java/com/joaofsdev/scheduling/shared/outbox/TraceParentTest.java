package com.joaofsdev.scheduling.shared.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class TraceParentTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN_ID = "00f067aa0ba902b7";

    @Test
    void shouldWriteTheCurrentSpanInW3cFormat() {
        Span span = Span.wrap(SpanContext.create(TRACE_ID, SPAN_ID, TraceFlags.getSampled(), TraceState.getDefault()));

        try (Scope ignored = span.makeCurrent()) {
            assertThat(TraceParent.current()).isEqualTo("00-" + TRACE_ID + "-" + SPAN_ID + "-01");
        }
    }

    @Test
    void shouldWriteNothingWithoutACurrentSpan() {
        assertThat(TraceParent.current()).isNull();
    }

    @Test
    void shouldTurnTheStoredValueBackIntoTheParentContext() {
        SpanContext parent = Span.fromContext(TraceParent.toContext("00-" + TRACE_ID + "-" + SPAN_ID + "-01"))
                .getSpanContext();

        assertThat(parent.getTraceId()).isEqualTo(TRACE_ID);
        assertThat(parent.getSpanId()).isEqualTo(SPAN_ID);
        assertThat(parent.isRemote()).isTrue();
        assertThat(parent.isSampled()).isTrue();
    }

    /** A missing or broken value must not stop the event from being published: it starts a new trace. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "not-a-traceparent", "00-00000000000000000000000000000000-00f067aa0ba902b7-01"})
    void shouldGiveTheRootContextForAMissingOrInvalidValue(String stored) {
        Context context = TraceParent.toContext(stored);

        assertThat(Span.fromContext(context).getSpanContext().isValid()).isFalse();
    }
}
