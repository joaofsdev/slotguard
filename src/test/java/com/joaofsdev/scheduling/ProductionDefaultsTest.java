package com.joaofsdev.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Settings that only matter in production, where no test runs: integration tests use the test
 * profile, which exposes more on purpose. This reads the files production uses (application.yml and
 * application-prod.yml) and checks what they would expose.
 */
class ProductionDefaultsTest {

    @Test
    void shouldExposeOnlyTheHealthEndpointByDefault() throws IOException {
        assertThat(property("application.yml", "management.endpoints.web.exposure.include")).isEqualTo("health");
        assertThat(property("application-prod.yml", "management.endpoints.web.exposure.include")).isNull();
    }

    @Test
    void shouldKeepRabbitMqOutOfLivenessAndReadiness() throws IOException {
        assertThat(property("application.yml", "management.endpoint.health.group.liveness.include"))
                .isEqualTo("livenessState");
        assertThat(property("application.yml", "management.endpoint.health.group.readiness.include"))
                .isEqualTo("readinessState, db");
    }

    @Test
    void shouldListenOnThePortThePlatformGives() throws IOException {
        assertThat(property("application.yml", "server.port")).isEqualTo("${PORT:8080}");
    }

    private static Object property(String file, String name) throws IOException {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
        return sources.getFirst().getProperty(name) == null ? null : String.valueOf(sources.getFirst().getProperty(name));
    }
}
