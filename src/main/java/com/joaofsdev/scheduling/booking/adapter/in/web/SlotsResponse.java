package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.joaofsdev.scheduling.booking.application.port.in.FindSlotsUseCase.DaySlots;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Free slots of one day. startAt/endAt are UTC instants (send startAt back to POST /bookings);
 * localStart is the same moment in the provider's time zone, for display.
 */
record SlotsResponse(LocalDate date, String timeZone, UUID offeringId, int durationMinutes, List<Slot> slots) {

    record Slot(Instant startAt, Instant endAt, @JsonFormat(pattern = "HH:mm") LocalTime localStart) {
    }

    static SlotsResponse from(DaySlots day) {
        ZoneId zone = day.timeZone();
        return new SlotsResponse(day.date(), zone.getId(), day.offeringId(), day.durationMinutes(),
                day.slots().stream().map(slot -> toSlot(slot, zone)).toList());
    }

    private static Slot toSlot(TimeSlot slot, ZoneId zone) {
        return new Slot(slot.start(), slot.end(), slot.start().atZone(zone).toLocalTime());
    }
}
