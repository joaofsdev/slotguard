package com.joaofsdev.scheduling.provider.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Objects;

/**
 * One recurring working window, e.g. MONDAY 09:00-12:00, in the provider's time zone.
 * Half-open interval [start, end): 09:00-12:00 and 12:00-13:00 touch but do not overlap.
 * A window never crosses midnight (end must be after start on the same day).
 */
public record AvailabilityWindow(DayOfWeek dayOfWeek, LocalTime start, LocalTime end) {

    public AvailabilityWindow {
        Objects.requireNonNull(dayOfWeek, "dayOfWeek");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new BusinessRuleException("invalid-availability-window",
                    "Window %s %s-%s must end after it starts".formatted(dayOfWeek, start, end));
        }
    }

    public boolean overlaps(AvailabilityWindow other) {
        return dayOfWeek == other.dayOfWeek
                && start.isBefore(other.end)
                && other.start.isBefore(end);
    }
}
