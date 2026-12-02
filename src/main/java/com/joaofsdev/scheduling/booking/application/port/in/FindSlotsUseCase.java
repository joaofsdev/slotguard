package com.joaofsdev.scheduling.booking.application.port.in;

import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

public interface FindSlotsUseCase {

    /**
     * Free slots of one offering on one date. The date is a calendar day in the PROVIDER's time
     * zone, because that is how the provider defines their working week.
     */
    DaySlots findFreeSlots(String providerSlug, UUID offeringId, LocalDate date);

    record DaySlots(LocalDate date, ZoneId timeZone, UUID offeringId, int durationMinutes, List<TimeSlot> slots) {
    }
}
