package com.joaofsdev.scheduling.shared.outbox;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Carries the trace across the outbox. The relay publishes later and on another thread, so the
 * trace of the HTTP request that created the event is gone by then. The writer saves it as a W3C
 * {@code traceparent} string (e.g. {@code 00-<trace id>-<span id>-01}) next to the event, and the
 * relay turns that string back into the parent of its publishing span: one trace from the
 * request to the consumer.
 */
final class TraceParent {

    private static final String HEADER = "traceparent";
    private static final W3CTraceContextPropagator W3C = W3CTraceContextPropagator.getInstance();

    private TraceParent() {
    }

    /** The current span as a traceparent string, or null when there is no (valid) current span. */
    static String current() {
        Map<String, String> carrier = new HashMap<>();
        W3C.inject(Context.current(), carrier, Map::put);
        return carrier.get(HEADER);
    }

    /**
     * The context to use as parent. Null or malformed (written by hand, another version) gives the
     * root context: the relay span then starts a new trace instead of failing the publication.
     */
    static Context toContext(String traceparent) {
        if (traceparent == null) {
            return Context.root();
        }
        return W3C.extract(Context.root(), Map.of(HEADER, traceparent), MapGetter.INSTANCE);
    }

    private enum MapGetter implements TextMapGetter<Map<String, String>> {
        INSTANCE;

        @Override
        public Iterable<String> keys(Map<String, String> carrier) {
            return Set.copyOf(carrier.keySet());
        }

        @Override
        public String get(Map<String, String> carrier, String key) {
            return carrier == null ? null : carrier.get(key);
        }
    }
}
