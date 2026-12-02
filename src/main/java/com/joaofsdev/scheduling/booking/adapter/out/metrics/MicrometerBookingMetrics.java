package com.joaofsdev.scheduling.booking.adapter.out.metrics;

import com.joaofsdev.scheduling.booking.application.port.out.BookingMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Prometheus names: {@code slotguard_bookings_confirmed_total}, {@code slotguard_bookings_conflicts_total}.
 * No tags: per-provider tags would create one time series per provider.
 *
 * <p>Not "slotguard.bookings.created": the Prometheus client drops a {@code _created} suffix from
 * counters (OpenMetrics reserves it), which would turn it into {@code slotguard_bookings_total}.
 */
@Component
class MicrometerBookingMetrics implements BookingMetrics {

    private final Counter created;
    private final Counter conflicts;

    MicrometerBookingMetrics(MeterRegistry registry) {
        this.created = Counter.builder("slotguard.bookings.confirmed")
                .description("Bookings created (counted at commit)")
                .register(registry);
        this.conflicts = Counter.builder("slotguard.bookings.conflicts")
                .description("Bookings refused because the slot was already taken (HTTP 409)")
                .register(registry);
    }

    /**
     * Called inside the booking transaction, which could still fail at commit. Counting after the
     * commit keeps the counter equal to the rows that really exist.
     */
    @Override
    public void bookingCreated() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            created.increment();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                created.increment();
            }
        });
    }

    /** The transaction rolls back after a conflict, so there is no commit to wait for. */
    @Override
    public void slotConflict() {
        conflicts.increment();
    }
}
