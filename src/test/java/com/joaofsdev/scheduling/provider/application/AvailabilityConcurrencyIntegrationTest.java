package com.joaofsdev.scheduling.provider.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.provider.application.port.in.ManageAvailabilityUseCase;
import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.time.DayOfWeek;
import java.time.LocalTime;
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
 * Concurrent "replace my availability" calls must behave as if they ran one after the other:
 * the final schedule is exactly one of the submitted schedules, never a mix of several.
 */
class AvailabilityConcurrencyIntegrationTest extends IntegrationTest {

    private static final int THREADS = 8;

    @Autowired
    private ManageAvailabilityUseCase availability;

    @Test
    void shouldKeepExactlyOneScheduleWhenReplacesRunConcurrently() throws Exception {
        UUID providerId = given.provider("ana-personal");
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(THREADS)) {
            for (int i = 0; i < THREADS; i++) {
                // Each thread submits a different, non-overlapping hour on Monday: 08-09, 09-10, ...
                AvailabilityWindow window = new AvailabilityWindow(
                        DayOfWeek.MONDAY, LocalTime.of(8 + i, 0), LocalTime.of(9 + i, 0));
                results.add(executor.submit(() -> {
                    startTogether.await();
                    return availability.replace(providerId, List.of(window));
                }));
            }
            startTogether.countDown();
            for (Future<?> result : results) {
                result.get(); // rethrows any failure from the worker thread
            }
        }

        assertThat(availability.get(providerId).windows()).hasSize(1);
    }
}
