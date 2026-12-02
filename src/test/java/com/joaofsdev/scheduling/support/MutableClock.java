package com.joaofsdev.scheduling.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A Clock that tests can set and move. Replaces the production Clock in integration tests, so
 * "now" is the same on every run and rules like "cannot book in the past" are testable.
 * Thread-safe, because the concurrency tests read it from many request threads.
 */
public class MutableClock extends Clock {

    /** Monday 2030-01-07 12:00 UTC: far enough in the future that no real date interferes. */
    public static final Instant DEFAULT_INSTANT = Instant.parse("2030-01-07T12:00:00Z");

    private final AtomicReference<Instant> now = new AtomicReference<>(DEFAULT_INSTANT);

    @Override
    public Instant instant() {
        return now.get();
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant(), zone);
    }

    public void setInstant(Instant instant) {
        now.set(instant);
    }

    public void advance(Duration duration) {
        now.updateAndGet(current -> current.plus(duration));
    }

    public void reset() {
        now.set(DEFAULT_INSTANT);
    }
}
