package com.joaofsdev.scheduling.notification.adapter.out.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.notification.adapter.out.email.ResendNotificationSender.ResendProperties;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Against a local HTTP server (the JDK's), standing in for Resend's API. */
class ResendNotificationSenderTest {

    private HttpServer server;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> idempotencyKey = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private volatile int status = 200;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/emails", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"id\":\"email-1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void shouldPostTheEmailWithTheMessageIdAsIdempotencyKey() {
        BookingNotification notification = notification();

        sender().send(notification);

        assertThat(authorization.get()).isEqualTo("Bearer test-key");
        assertThat(idempotencyKey.get()).isEqualTo(notification.idempotencyKey().toString());
        assertThat(body.get()).contains("\"to\":[\"bob@example.com\"]", "\"subject\":\"Your booking is confirmed\"",
                "\"from\":\"SlotGuard <bookings@example.com>\"");
    }

    /** A failed send must throw, so the message is retried instead of being acked. */
    @Test
    void shouldThrowWhenResendAnswersWithAnError() {
        status = 500;

        assertThatThrownBy(() -> sender().send(notification())).isInstanceOf(RestClientException.class);
    }

    @Test
    void shouldRefuseToStartWithoutAnApiKey() {
        assertThatThrownBy(() -> new ResendNotificationSender(RestClient.builder(),
                new ResendProperties("", "SlotGuard <bookings@example.com>", baseUrl())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RESEND_API_KEY");
    }

    @Test
    void shouldNotExposeTheApiKeyInToString() {
        assertThat(new ResendProperties("test-key", "x", baseUrl()).toString()).doesNotContain("test-key");
    }

    private ResendNotificationSender sender() {
        return new ResendNotificationSender(RestClient.builder(),
                new ResendProperties("test-key", "SlotGuard <bookings@example.com>", baseUrl()));
    }

    private String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private static BookingNotification notification() {
        return new BookingNotification(UUID.randomUUID(), NotificationType.BOOKING_CONFIRMED, UUID.randomUUID(),
                UUID.randomUUID(), "bob@example.com", Instant.parse("2030-01-08T13:00:00Z"),
                ZoneId.of("America/Sao_Paulo"));
    }
}
