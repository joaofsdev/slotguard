package com.joaofsdev.scheduling.notification.adapter.out.email;

import com.joaofsdev.scheduling.notification.application.port.out.NotificationSender;
import com.joaofsdev.scheduling.notification.domain.BookingNotification;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Sends a real e-mail through Resend's HTTP API. Active only with slotguard.notification.sender=resend
 * and RESEND_API_KEY set.
 *
 * <ul>
 *   <li>{@code Idempotency-Key} = the message id: if a redelivered message sends the same e-mail
 *       again (sent, then the database commit failed), Resend drops the copy.</li>
 *   <li>Short timeouts: this call runs inside the consumer's transaction, so it must not hold a
 *       database connection for long. A timeout throws, and the message is retried.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "slotguard.notification.sender", havingValue = "resend")
class ResendNotificationSender implements NotificationSender {

    private final RestClient http;
    private final String from;

    ResendNotificationSender(RestClient.Builder builder, ResendProperties properties) {
        if (!StringUtils.hasText(properties.apiKey())) {
            throw new IllegalStateException("slotguard.notification.sender=resend needs RESEND_API_KEY");
        }
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(2));
        timeouts.setReadTimeout(Duration.ofSeconds(5));
        this.http = builder
                .baseUrl(properties.baseUrl())
                .requestFactory(timeouts)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                .build();
        this.from = properties.from();
    }

    @Override
    public String channel() {
        return "email";
    }

    @Override
    public void send(BookingNotification notification) {
        http.post()
                .uri("/emails")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", notification.idempotencyKey().toString())
                .body(new Email(from, List.of(notification.recipientEmail()), notification.subject(), notification.text()))
                .retrieve()
                .toBodilessEntity(); // 4xx/5xx throw, so the message is retried
    }

    record Email(String from, List<String> to, String subject, String text) {
    }

    /**
     * @param apiKey  from RESEND_API_KEY; never logged
     * @param from    sender address, e.g. "SlotGuard &lt;bookings@your-domain&gt;"
     * @param baseUrl overridable for tests
     */
    @ConfigurationProperties("slotguard.notification.resend")
    record ResendProperties(String apiKey, String from, String baseUrl) {

        ResendProperties {
            if (!StringUtils.hasText(baseUrl)) {
                baseUrl = "https://api.resend.com";
            }
        }

        @Override
        public String toString() {
            return "ResendProperties[from=" + from + ", baseUrl=" + baseUrl + "]"; // no api key
        }
    }
}
