package com.joaofsdev.scheduling.support;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Tests run without the OpenTelemetry agent, where the production OpenTelemetry bean is a no-op.
 * This real SDK replaces it and keeps every finished span in memory, so tests can check the manual
 * spans and their parent/child links. (The agent's automatic spans, HTTP, JDBC and RabbitMQ, are
 * not created in tests.)
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestTracingConfiguration {

    @Bean
    InMemorySpanExporter spanExporter() {
        return InMemorySpanExporter.create();
    }

    /** Not registered as the global instance: only beans that inject it use it. */
    @Bean
    @Primary
    OpenTelemetry testOpenTelemetry(InMemorySpanExporter spanExporter) {
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter)) // exported as soon as it ends
                .build();
        return OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build();
    }
}
