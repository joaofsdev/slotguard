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
     * 2030-03-10, New York: at 02:00 clocks jump to 03:00. Local 02:00 and 02:30 do not exist and
     * must not be offered. The remaining starts are 30 minutes apart in real time, with no duplicates.
     */
    @Test
    void shouldSkipLocalTimesThatDoNotExistWhenClocksSpringForward() {
        LocalDate springForward = LocalDate.of(2030, 3, 10);

        List<TimeSlot> slots = calculator.candidateSlots(springForward, NEW_YORK,
                List.of(window(DayOfWeek.SUNDAY, "01:00", "04:00")), Duration.ofMinutes(30));

        assertThat(starts(slots)).doesNotHaveDuplicates().containsExactly(
                Instant.parse("2030-03-10T06:00:00Z"), // 01:00 EST (UTC-5)
                Instant.parse("2030-03-10T06:15:00Z"),
                Instant.parse("2030-03-10T06:30:00Z"),
                Instant.parse("2030-03-10T06:45:00Z"),
                Instant.parse("2030-03-10T07:00:00Z"), // 03:00 EDT (UTC-4)
                Instant.parse("2030-03-10T07:15:00Z"),
                Instant.parse("2030-03-10T07:30:00Z"));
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
