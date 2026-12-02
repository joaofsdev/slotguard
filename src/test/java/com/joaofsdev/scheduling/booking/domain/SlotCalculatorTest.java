package com.joaofsdev.scheduling.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class SlotCalculatorTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo"); // UTC-3, no DST since 2019
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final LocalDate TUESDAY = LocalDate.of(2030, 1, 8);
    private static final Instant LONG_AGO = Instant.parse("2000-01-01T00:00:00Z");

    private final SlotCalculator calculator = new SlotCalculator(Duration.ofMinutes(15));

    @Test
    void shouldOfferStartsEvery15MinutesThatFitInsideTheWindow() {
        List<TimeSlot> slots = calculator.candidateSlots(TUESDAY, SAO_PAULO,
                List.of(window(DayOfWeek.TUESDAY, "09:00", "10:00")), Duration.ofMinutes(30));

        // 09:00, 09:15, 09:30 local (UTC-3); 09:45 would end at 10:15, past the window.
        assertThat(starts(slots)).containsExactly(
                Instant.parse("2030-01-08T12:00:00Z"),
                Instant.parse("2030-01-08T12:15:00Z"),
                Instant.parse("2030-01-08T12:30:00Z"));
        assertThat(slots.getFirst().end()).isEqualTo(Instant.parse("2030-01-08T12:30:00Z"));
    }

    @Test
    void shouldIgnoreWindowsOfOtherDays() {
        List<TimeSlot> slots = calculator.candidateSlots(TUESDAY, SAO_PAULO,
                List.of(window(DayOfWeek.MONDAY, "09:00", "18:00")), Duration.ofMinutes(60));

        assertThat(slots).isEmpty();
    }

    @Test
    void shouldOfferNothingWhenDurationIsLongerThanTheWindow() {
        List<TimeSlot> slots = calculator.candidateSlots(TUESDAY, SAO_PAULO,
                List.of(window(DayOfWeek.TUESDAY, "09:00", "10:00")), Duration.ofMinutes(90));

        assertThat(slots).isEmpty();
    }

    /**
     * 2026-03-08, New York: at 02:00 EST clocks jump to 03:00 EDT. The window 01:00-04:00 lasts only
     * two real hours; local 02:xx does not exist and is never offered. Starts stay 15 real minutes apart.
     */
    @Test
    void shouldSkipLocalTimesThatDoNotExistWhenClocksSpringForward() {
        LocalDate springForward = LocalDate.of(2026, 3, 8);

        List<TimeSlot> slots = calculator.candidateSlots(springForward, NEW_YORK,
                List.of(window(DayOfWeek.SUNDAY, "01:00", "04:00")), Duration.ofMinutes(30));

        assertThat(starts(slots)).doesNotHaveDuplicates().containsExactly(
                Instant.parse("2026-03-08T06:00:00Z"), // 01:00 EST (UTC-5)
                Instant.parse("2026-03-08T06:15:00Z"),
                Instant.parse("2026-03-08T06:30:00Z"),
                Instant.parse("2026-03-08T06:45:00Z"),
                Instant.parse("2026-03-08T07:00:00Z"), // 03:00 EDT (UTC-4)
                Instant.parse("2026-03-08T07:15:00Z"),
                Instant.parse("2026-03-08T07:30:00Z")); // ends 08:00Z = 04:00 EDT
        assertThat(slots).allSatisfy(slot -> assertThat(slot.start().atZone(NEW_YORK).getHour()).isNotEqualTo(2));
    }

    /**
     * 2026-11-01, New York: at 02:00 EDT clocks go back to 01:00 EST, so 01:00-01:59 happens twice.
     * The window 01:00-02:00 therefore lasts two real hours, and both 01:xx hours are offered:
     * the provider is really available during both.
     */
    @Test
    void shouldOfferTheRepeatedHourTwiceWhenClocksFallBack() {
        LocalDate fallBack = LocalDate.of(2026, 11, 1);

        List<TimeSlot> slots = calculator.candidateSlots(fallBack, NEW_YORK,
                List.of(window(DayOfWeek.SUNDAY, "01:00", "02:00")), Duration.ofMinutes(30));

        assertThat(starts(slots)).doesNotHaveDuplicates().containsExactly(
                Instant.parse("2026-11-01T05:00:00Z"), // 01:00 EDT (UTC-4), first time
                Instant.parse("2026-11-01T05:15:00Z"),
                Instant.parse("2026-11-01T05:30:00Z"),
                Instant.parse("2026-11-01T05:45:00Z"),
                Instant.parse("2026-11-01T06:00:00Z"), // 01:00 EST (UTC-5), second time
                Instant.parse("2026-11-01T06:15:00Z"),
                Instant.parse("2026-11-01T06:30:00Z")); // ends 07:00Z = 02:00 EST
    }

    /**
     * Windows 00:00-01:30 and 01:30-03:00 touch at an ambiguous local time on 2026-11-01. The first
     * ends at the last 01:30 (06:30Z) and the second starts at the first one (05:30Z), so their real
     * intervals overlap: each start must still be listed once, in order.
     */
    @Test
    void shouldListEachStartOnceWhenWindowsTouchAtARepeatedLocalTime() {
        LocalDate fallBack = LocalDate.of(2026, 11, 1);

        List<TimeSlot> slots = calculator.candidateSlots(fallBack, NEW_YORK, List.of(
                window(DayOfWeek.SUNDAY, "00:00", "01:30"),
                window(DayOfWeek.SUNDAY, "01:30", "03:00")), Duration.ofMinutes(60));

        assertThat(starts(slots)).doesNotHaveDuplicates().isSorted();
        assertThat(slots.getFirst().start()).isEqualTo(Instant.parse("2026-11-01T04:00:00Z")); // 00:00 EDT
        assertThat(slots.getLast().start()).isEqualTo(Instant.parse("2026-11-01T07:00:00Z"));  // 02:00 EST
    }

    @Test
    void shouldExcludeSlotsOverlappingBusyTimeButKeepAdjacentOnes() {
        TimeSlot busy = new TimeSlot(Instant.parse("2030-01-08T12:30:00Z"), Instant.parse("2030-01-08T13:00:00Z"));

        List<TimeSlot> free = calculator.freeSlots(TUESDAY, SAO_PAULO,
                List.of(window(DayOfWeek.TUESDAY, "09:00", "10:30")), Duration.ofMinutes(30), List.of(busy), LONG_AGO);

        // 09:00-09:30 ends exactly when busy starts, 10:00-10:30 starts exactly when it ends: both free.
        assertThat(starts(free)).containsExactly(
                Instant.parse("2030-01-08T12:00:00Z"),
                Instant.parse("2030-01-08T13:00:00Z"));
    }

    @Test
    void shouldExcludeSlotsThatStartAtOrBeforeNow() {
        Instant now = Instant.parse("2030-01-08T12:15:00Z"); // 09:15 local

        List<TimeSlot> free = calculator.freeSlots(TUESDAY, SAO_PAULO,
                List.of(window(DayOfWeek.TUESDAY, "09:00", "10:00")), Duration.ofMinutes(30), List.of(), now);

        assertThat(starts(free)).containsExactly(Instant.parse("2030-01-08T12:30:00Z"));
    }

    private static AvailabilityWindow window(DayOfWeek day, String start, String end) {
        return new AvailabilityWindow(day, LocalTime.parse(start), LocalTime.parse(end));
    }

    private static List<Instant> starts(List<TimeSlot> slots) {
        return slots.stream().map(TimeSlot::start).toList();
    }
}
