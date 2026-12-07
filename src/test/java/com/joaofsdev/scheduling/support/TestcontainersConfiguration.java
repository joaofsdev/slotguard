package com.joaofsdev.scheduling.support;

import eu.rekawek.toxiproxy.ToxiproxyClient;
import java.io.IOException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.containers.ToxiproxyContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Real infrastructure for integration tests. The containers live as long as the Spring test
 * context, which is cached and shared by every test class with the same configuration.
 *
 * <p>PostgreSQL: @ServiceConnection points the DataSource at the container.
 *
 * <p>RabbitMQ: the application does NOT connect to it directly but through Toxiproxy, a TCP proxy
 * in another container on the same Docker network. {@link BrokerConnection} can then cut and
 * restore the connection on demand, which is how the "broker is down while booking" test works,
 * without stopping the broker (a restarted container would get a different mapped port).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final String RABBIT_ALIAS = "rabbitmq";
    private static final int PROXY_PORT = 8666; // first of the ports the Toxiproxy container exposes

    /** Same major version as production (Neon runs PostgreSQL 18) and compose.yaml. */
    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:18"));
    }

    @Bean
    Network brokerNetwork() {
        return Network.newNetwork();
    }

    @Bean
    RabbitMQContainer rabbit(Network brokerNetwork) {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:3-management"))
                .withNetwork(brokerNetwork)
                .withNetworkAliases(RABBIT_ALIAS);
    }

    @Bean
    ToxiproxyContainer toxiproxy(Network brokerNetwork) {
        return new ToxiproxyContainer(DockerImageName.parse("ghcr.io/shopify/toxiproxy:2.9.0"))
                .withNetwork(brokerNetwork);
    }

    /** Both containers are already started when beans that depend on them are created. */
    @Bean
    BrokerConnection brokerConnection(ToxiproxyContainer toxiproxy, RabbitMQContainer rabbit) throws IOException {
        ToxiproxyClient client = new ToxiproxyClient(toxiproxy.getHost(), toxiproxy.getControlPort());
        return new BrokerConnection(client.createProxy("rabbitmq", "0.0.0.0:" + PROXY_PORT, RABBIT_ALIAS + ":5672"));
    }

    /** spring.rabbitmq.* point at the proxy, not at the broker. */
    @Bean
    DynamicPropertyRegistrar rabbitProperties(ToxiproxyContainer toxiproxy, RabbitMQContainer rabbit,
                                              BrokerConnection brokerConnection) {
        return registry -> {
            registry.add("spring.rabbitmq.host", toxiproxy::getHost);
            registry.add("spring.rabbitmq.port", () -> toxiproxy.getMappedPort(PROXY_PORT));
            registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
            registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        };
    }

    /** Wins over the production Clock bean wherever a Clock is injected. */
    @Bean
    @Primary
    MutableClock mutableClock() {
        return new MutableClock();
    }
}
