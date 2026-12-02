package com.joaofsdev.scheduling.notification.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.BookingEventReceived;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.Outcome;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The same message handled by 10 transactions at the same instant (e.g. two consumers after a
 * redelivery). The primary key of processed_message decides: the first INSERT wins, the others wait
 * for it to commit and then insert nothing. Exactly one notification.
 */
class IdempotentConsumerConcurrencyIntegrationTest extends IntegrationTest {

    private static final int DELIVERIES = 10;

    @Autowired
    private HandleBookingEventUseCase useCase;

    @Test
    void shouldSendExactlyOneNotificationWhenTheSameMessageIsHandledInParallel() throws Exception {
        BookingEventReceived event = new BookingEventReceived(UUID.randomUUID(), NotificationType.BOOKING_CONFIRMED,
                UUID.randomUUID(), given.customer("bob@example.com"), Instant.parse("2030-01-08T13:00:00Z"),
                ZoneId.of("America/Sao_Paulo"));

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Outcome>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(DELIVERIES)) {
            for (int i = 0; i < DELIVERIES; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return useCase.handle(event);
                }));
            }
            start.countDown();
        }
        List<Outcome> outcomes = new ArrayList<>();
        for (Future<Outcome> result : results) {
            outcomes.add(result.get());
        }

        assertThat(outcomes).containsOnlyOnce(Outcome.SENT);
        assertThat(outcomes).filteredOn(Outcome.DUPLICATE::equals).hasSize(DELIVERIES - 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_log", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_message", Integer.class)).isEqualTo(1);
    }
}
