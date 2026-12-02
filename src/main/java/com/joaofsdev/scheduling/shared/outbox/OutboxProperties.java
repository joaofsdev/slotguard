package com.joaofsdev.scheduling.shared.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings bound from {@code slotguard.outbox.*}.
 *
 * @param relay how and how often pending events are published
 */
@ConfigurationProperties("slotguard.outbox")
public record OutboxProperties(Relay relay) {

    /**
     * @param enabled        run the relay on a schedule (tests turn it off and call it directly)
     * @param interval       pause between the end of one run and the start of the next
     * @param batchSize      events locked and published per run
     * @param confirmTimeout how long to wait for the broker's ack of one event
     */
    public record Relay(boolean enabled, Duration interval, int batchSize, Duration confirmTimeout) {
    }
}
