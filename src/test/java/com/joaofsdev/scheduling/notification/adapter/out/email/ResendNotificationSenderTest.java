package com.joaofsdev.scheduling.notification.adapter.out.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.notification.adapter.out.email.ResendNotificationSender.ResendProperties;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.joaofsdev.scheduling.support.FakeResendApi;
import com.joaofsdev.scheduling.support.FakeResendApi.ReceivedEmail;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** The sender alone, against a local fake of Resend's API. */
class ResendNotificationSenderTest {

    private FakeResendApi resend;

    @BeforeEach
    void startFakeResend() {
        resend = FakeResendApi.start();
    }

    @AfterEach
    void stopFakeResend() {
        resend.stop();
    }

    @Test
    void shouldPostTheEmailWithTheMessageIdAsIdempotencyKey() {
        BookingNotification notification = notification();

        sender().send(notification);

        assertThat(resend.received()).hasSize(1);
        ReceivedEmail email = resend.received().getFirst();
        assertThat(email.authorization()).isEqualTo("Bearer test-key");
        assertThat(email.idempotencyKey()).isEqualTo(notification.idempotencyKey().toString());
        assertThat(email.body()).contains("\"to\":[\"bob@example.com\"]", "\"subject\":\"Your booking is confirmed\"",
                "\"from\":\"SlotGuard <bookings@example.com>\"");
    }

    /** A failed send must throw, so the message is retried instead of being acked. */
    @Test
    void shouldThrowWhenResendAnswersWithAnError() {
        resend.answerWith(500);

        assertThatThrownBy(() -> sender().send(notification())).isInstanceOf(RestClientException.class);
    }

    @Test
    void shouldRefuseToStartWithoutAnApiKey() {
        assertThatThrownBy(() -> new ResendNotificationSender(RestClient.builder(),
                new ResendProperties("", "SlotGuard <bookings@example.com>", resend.baseUrl())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RESEND_API_KEY");
    }

    @Test
    void shouldNotExposeTheApiKeyInToString() {
        assertThat(new ResendProperties("test-key", "x", resend.baseUrl()).toString()).doesNotContain("test-key");
    }

    private ResendNotificationSender sender() {
        return new ResendNotificationSender(RestClient.builder(),
                new ResendProperties("test-key", "SlotGuard <bookings@example.com>", resend.baseUrl()));
    }

    private static BookingNotification notification() {
        return new BookingNotification(UUID.randomUUID(), NotificationType.BOOKING_CONFIRMED, UUID.randomUUID(),
                UUID.randomUUID(), "bob@example.com", Instant.parse("2030-01-08T13:00:00Z"),
                ZoneId.of("America/Sao_Paulo"));
    }
}
