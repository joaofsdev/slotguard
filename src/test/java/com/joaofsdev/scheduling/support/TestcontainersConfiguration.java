package com.joaofsdev.scheduling.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Real infrastructure for integration tests. @ServiceConnection points the DataSource at the
 * container, so there are no hard-coded URLs or ports. The container lives as long as the Spring
 * test context, which is cached and shared by every test class with the same configuration.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    /** Same major version as production (Neon) and compose.yaml. */
    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"));
    }

    /** Wins over the production Clock bean wherever a Clock is injected. */
    @Bean
    @Primary
    MutableClock mutableClock() {
        return new MutableClock();
    }
}
