package com.joaofsdev.scheduling.booking.domain;

import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Turns a provider's weekly windows into bookable time slots for one date.
 *
 * <p>Rules:
 * <ul>
 *   <li>Windows are in the provider's local time; slots are absolute instants (UTC).</li>
 *   <li>Starts are on a grid: window start, then every {@code step} (15 min by default).</li>
 *   <li>A slot lasts the offering's duration in real elapsed time and must end by the window end.</li>
 * </ul>
 *
 * <p>Daylight saving time: when clocks jump forward, local times inside the gap (e.g. 02:30 in
 * New York on the spring change) do not exist and are skipped. When clocks go back, an ambiguous
 * local time (01:30 happening twice) is taken at its first occurrence (Java's default), so the
 * repeated hour is not offered twice.
 *
 * <p>The same candidate list serves two purposes: listing free slots, and validating a booking
 * request. A requested start is valid only if it is one of these candidates, so what the API shows
 * and what it accepts can never disagree.
 */
public final class SlotCalculator {

    private final Duration step;

    public SlotCalculator(Duration step) {
        Objects.requireNonNull(step, "step");
        if (step.isZero() || step.isNegative()) {
            throw new IllegalArgumentException("step must be positive");
        }
        this.step = step;
    }

    /** Every slot the windows allow on that date, ignoring existing bookings and the current time. */
    public List<TimeSlot> candidateSlots(LocalDate date, ZoneId zone, List<AvailabilityWindow> windows,
                                         Duration duration) {
        List<TimeSlot> slots = new ArrayList<>();
        for (AvailabilityWindow window : windows) {
            if (window.dayOfWeek() != date.getDayOfWeek()) {
                continue;
            }
            LocalDateTime windowStartLocal = date.atTime(window.start());
            LocalDateTime windowEndLocal = date.atTime(window.end());
            Instant windowEnd = ZonedDateTime.of(windowEndLocal, zone).toInstant();

            for (LocalDateTime localStart = windowStartLocal; localStart.isBefore(windowEndLocal);
                 localStart = localStart.plus(step)) {
                ZonedDateTime zonedStart = ZonedDateTime.of(localStart, zone);
                if (!zonedStart.toLocalDateTime().equals(localStart)) {
                    continue; // inside a DST gap: Java moved it forward, this local time does not exist
                }
                Instant start = zonedStart.toInstant();
                Instant end = start.plus(duration);
                if (end.isAfter(windowEnd)) {
                    break; // later starts end even later
                }
                slots.add(new TimeSlot(start, end));
            }
        }
        return slots;
    }

    /** Candidates that start after {@code now} and do not overlap any busy interval. */
    public List<TimeSlot> freeSlots(LocalDate date, ZoneId zone, List<AvailabilityWindow> windows, Duration duration,
                                    List<TimeSlot> busy, Instant now) {
        return candidateSlots(date, zone, windows, duration).stream()
                .filter(slot -> slot.start().isAfter(now))
                .filter(slot -> busy.stream().noneMatch(slot::overlaps))
                .toList();
    }
}
