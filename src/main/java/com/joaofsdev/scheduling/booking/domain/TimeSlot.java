package com.joaofsdev.scheduling.booking.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A half-open interval of absolute time [start, end), in UTC instants. Half-open means a slot
 * ending at 11:00 and another starting at 11:00 do not overlap: the same rule as the database's
 * tstzrange(start_at, end_at, '[)').
 */
public record TimeSlot(Instant start, Instant end) {

    public TimeSlot {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("end must be after start");
        }
    }

    public boolean overlaps(TimeSlot other) {
        return start.isBefore(other.end) && other.start.isBefore(end);
    }
}
