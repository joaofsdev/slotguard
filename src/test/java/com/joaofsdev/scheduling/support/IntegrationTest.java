package com.joaofsdev.scheduling.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joaofsdev.scheduling.notification.adapter.in.messaging.NotificationQueues;
import com.joaofsdev.scheduling.shared.security.JwtProperties;
import com.joaofsdev.scheduling.shared.security.SecurityConfig;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base class for integration tests: full application context, real PostgreSQL and RabbitMQ in
 * containers, clean tables, empty queues, no recorded spans and a reset clock before every test. Every subclass shares one cached context
 * (same annotations), so the container starts once per test run.
 *
 * <p>RANDOM_PORT starts a real HTTP server, needed by the concurrency tests that fire parallel
 * requests over the network. MockMvc still works for the other tests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, TestTracingConfiguration.class})
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected ObjectMapper objectMapper;

    @LocalServerPort
    protected int port;

    @Autowired
    protected BrokerConnection broker;

    @Autowired
    protected InMemorySpanExporter spans;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    protected TestData given;

    @BeforeEach
    void resetState() {
        broker.restore(); // in case a test cut it and failed before restoring
        amqpAdmin.purgeQueue(NotificationQueues.BOOKING_EVENTS, false);
        amqpAdmin.purgeQueue(NotificationQueues.BOOKING_EVENTS_DLQ, false);
        DatabaseCleaner.clean(jdbc);
        clock.reset();
        spans.reset();
        given = new TestData(jdbc, clock);
    }

    /**
     * A real signed access token for a user, without going through BCrypt and /auth/login.
     * Used by tests that call the server over HTTP.
     */
    protected String accessToken(UUID userId, String role) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenTtl()))
                .claim(SecurityConfig.ROLES_CLAIM, List.of(role))
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    protected String baseUrl() {
        return "http://localhost:" + port;
    }
}
