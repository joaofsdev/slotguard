package com.joaofsdev.scheduling.provider.domain;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.TUESDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WeeklyAvailabilityTest {

    private static final UUID PROVIDER = UUID.randomUUID();

    @Test
    void shouldSortWindowsByDayAndStart() {
        WeeklyAvailability availability = new WeeklyAvailability(PROVIDER, List.of(
                window(TUESDAY, "09:00", "12:00"),
                window(MONDAY, "13:00", "18:00"),
                window(MONDAY, "09:00", "12:00")));

        assertThat(availability.windows()).containsExactly(
                window(MONDAY, "09:00", "12:00"),
                window(MONDAY, "13:00", "18:00"),
                window(TUESDAY, "09:00", "12:00"));
    }

    @Test
    void shouldAcceptAdjacentWindowsBecauseIntervalsAreHalfOpen() {
        WeeklyAvailability availability = new WeeklyAvailability(PROVIDER, List.of(
                window(MONDAY, "09:00", "12:00"),
                window(MONDAY, "12:00", "13:00")));

        assertThat(availability.windowsOn(MONDAY)).hasSize(2);
    }

    @Test
    void shouldRejectOverlappingWindowsOnTheSameDay() {
        assertThatThrownBy(() -> new WeeklyAvailability(PROVIDER, List.of(
                window(MONDAY, "09:00", "12:00"),
                window(MONDAY, "11:30", "14:00"))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("overlap");
    }

    @Test
    void shouldDetectOverlapWithAWindowContainedInAnother() {
        assertThatThrownBy(() -> new WeeklyAvailability(PROVIDER, List.of(
                window(MONDAY, "08:00", "18:00"),
                window(MONDAY, "10:00", "11:00"))))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void shouldAllowSameHoursOnDifferentDays() {
        WeeklyAvailability availability = new WeeklyAvailability(PROVIDER, List.of(
                window(MONDAY, "09:00", "12:00"),
                window(TUESDAY, "09:00", "12:00")));

        assertThat(availability.windowsOn(TUESDAY)).containsExactly(window(TUESDAY, "09:00", "12:00"));
    }

    @Test
    void shouldRejectWindowThatEndsBeforeItStarts() {
        assertThatThrownBy(() -> window(MONDAY, "12:00", "09:00"))
                .isInstanceOf(BusinessRuleException.class);
    }

    private static AvailabilityWindow window(DayOfWeek day, String start, String end) {
        return new AvailabilityWindow(day, LocalTime.parse(start), LocalTime.parse(end));
    }
}
