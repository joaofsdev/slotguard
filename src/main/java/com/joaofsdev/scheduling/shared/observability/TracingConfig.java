package com.joaofsdev.scheduling.shared.observability;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tracing is done by the OpenTelemetry Java agent (HTTP, JDBC, RabbitMQ...). The application code
 * only creates the few spans the agent cannot know about (booking.create, outbox.relay), through
 * this Tracer.
 *
 * <p>With the agent attached, {@link GlobalOpenTelemetry} is the agent's implementation, so manual
 * and automatic spans end up in the same traces. Without it, it is a no-op. Tests replace this bean
 * with an in-memory SDK to check the spans.
 */
@Configuration
public class TracingConfig {

    public static final String INSTRUMENTATION_SCOPE = "com.joaofsdev.slotguard";

    @Bean
    OpenTelemetry openTelemetry() {
        return GlobalOpenTelemetry.get();
    }

    @Bean
    Tracer tracer(OpenTelemetry openTelemetry) {
        return openTelemetry.getTracer(INSTRUMENTATION_SCOPE);
    }
}
