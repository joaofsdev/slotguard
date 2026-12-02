package com.joaofsdev.scheduling.shared.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the relay on a fixed delay (the next run starts {@code interval} after the previous one ends,
 * so runs of one instance never overlap). A separate bean from {@link OutboxRelay} so the call goes
 * through the Spring proxy and {@code @Transactional} applies.
 *
 * <p>While a run publishes a full batch, more events are probably waiting, so it keeps going
 * instead of sleeping. Off in tests (slotguard.outbox.relay.enabled=false).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "slotguard.outbox.relay.enabled", havingValue = "true")
class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final OutboxRelay relay;
    private final OutboxProperties properties;

    OutboxRelayScheduler(OutboxRelay relay, OutboxProperties properties) {
        this.relay = relay;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${slotguard.outbox.relay.interval}")
    void run() {
        try {
            int published;
            do {
                published = relay.publishPending();
            } while (published == properties.relay().batchSize());
        } catch (RuntimeException ex) {
            // Never let one failed run stop the schedule; the events stay pending for the next one.
            log.error("Outbox relay run failed", ex);
        }
    }
}
