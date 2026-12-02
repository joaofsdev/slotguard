package com.joaofsdev.scheduling.shared.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@code slotguard_outbox_pending}: events written but not yet confirmed by the broker. Near zero
 * normally; a value that keeps growing means the broker is down or the relay is stuck, and is the
 * signal to alert on.
 *
 * <p>Read from the database at each scrape (counted with the partial index on pending rows), so it
 * is exact across several app instances, unlike an in-memory counter.
 */
@Component
class OutboxMetrics implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(OutboxMetrics.class);

    private final JdbcClient jdbc;

    OutboxMetrics(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("slotguard.outbox.pending", this, OutboxMetrics::countPending)
                .description("Outbox events not yet published")
                .register(registry);
    }

    private double countPending() {
        try {
            return jdbc.sql("SELECT count(*) FROM outbox_event WHERE published_at IS NULL")
                    .query(Long.class)
                    .single();
        } catch (DataAccessException ex) {
            log.debug("Could not count pending outbox events: {}", ex.getMessage());
            return Double.NaN; // "unknown", not 0: a database outage must not look like an empty outbox
        }
    }
}
