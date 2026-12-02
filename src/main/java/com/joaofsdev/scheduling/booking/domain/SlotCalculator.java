package com.joaofsdev.scheduling.booking.domain;

import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Turns a provider's weekly windows into bookable time slots for one date.
 *
 * <p>Rules:
 * <ul>
 *   <li>Windows are in the provider's local time; slots are absolute instants (UTC).</li>
 *   <li>The window is first turned into a real interval [start, end) of instants. Starts are then
 *       on a grid inside it: window start, then every {@code step} (15 min by default) of real time.</li>
 *   <li>A slot lasts the offering's duration in real elapsed time and must end by the window end.</li>
 * </ul>
 *
 * <p>Daylight saving time falls out of the first step, because the interval is measured in real time:
 * <ul>
 *   <li>Clocks jump forward (New York, 02:00 EST becomes 03:00 EDT): a 01:00-04:00 window lasts two
 *       real hours and no slot has a local start in the missing 02:xx hour.</li>
 *   <li>Clocks go back (02:00 EDT becomes 01:00 EST): a 01:00-02:00 window lasts two real hours and
 *       both 01:xx hours are offered. The window start takes the first occurrence of an ambiguous
 *       local time and the window end the last one, so the provider's whole real time is used.</li>
 *   <li>A window boundary that falls inside the gap is moved forward by the gap (Java's default).</li>
 * </ul>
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
            Instant windowStart = ZonedDateTime.of(date.atTime(window.start()), zone).toInstant();
            Instant windowEnd = ZonedDateTime.of(date.atTime(window.end()), zone)
                    .withLaterOffsetAtOverlap()
                    .toInstant();

            for (Instant start = windowStart; !start.plus(duration).isAfter(windowEnd); start = start.plus(step)) {
                slots.add(new TimeSlot(start, start.plus(duration)));
            }
        }
        // Two windows can cover the same real time when they touch at a repeated local time
        // (00:00-01:30 and 01:30-03:00 on the day clocks fall back): list each slot once, in order.
        return slots.stream().distinct().sorted(Comparator.comparing(TimeSlot::start)).toList();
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
