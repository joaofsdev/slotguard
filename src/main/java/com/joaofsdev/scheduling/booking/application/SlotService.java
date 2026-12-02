package com.joaofsdev.scheduling.booking.application;

import com.joaofsdev.scheduling.booking.application.port.in.FindSlotsUseCase;
import com.joaofsdev.scheduling.booking.application.port.out.BookingRepository;
import com.joaofsdev.scheduling.booking.domain.SlotCalculator;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.provider.application.port.in.ProviderScheduleQuery;
import com.joaofsdev.scheduling.provider.application.port.in.ProviderScheduleQuery.ProviderSchedule;
import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lists free slots. This is a snapshot: a slot shown as free can be taken a millisecond later.
 * That is fine, because booking does not trust this list; the database constraint decides.
 */
@Service
public class SlotService implements FindSlotsUseCase {

    private final ProviderScheduleQuery schedules;
    private final BookingRepository bookings;
    private final SlotCalculator calculator;
    private final Clock clock;

    public SlotService(ProviderScheduleQuery schedules, BookingRepository bookings, BookingProperties properties,
                       Clock clock) {
        this.schedules = schedules;
        this.bookings = bookings;
        this.calculator = new SlotCalculator(properties.slotStep());
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public DaySlots findFreeSlots(String providerSlug, UUID offeringId, LocalDate date) {
        ProviderSchedule schedule = schedules.scheduleBySlug(providerSlug);
        Offering offering = schedules.activeOffering(offeringId);
        if (!offering.belongsTo(schedule.provider().id())) {
            throw new ResourceNotFoundException("Offering", offeringId);
        }

        ZoneId zone = schedule.provider().timeZone();
        // The provider's calendar day as absolute instants (not always 24h long: DST).
        Instant dayStart = date.atStartOfDay(zone).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant();
        List<TimeSlot> busy = bookings.findConfirmedOverlapping(schedule.provider().id(), dayStart, dayEnd);

        List<TimeSlot> free = calculator.freeSlots(date, zone, schedule.availability().windows(),
                offering.duration(), busy, clock.instant());
        return new DaySlots(date, zone, offering.id(), offering.durationMinutes(), free);
    }
}
