package com.joaofsdev.scheduling.provider.application.port.in;

import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.provider.domain.Provider;
import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import java.util.UUID;

/**
 * Read-only view of a provider's schedule, for the booking module. This interface is the only
 * way booking reads provider data (enforced by ArchitectureTest).
 *
 * <p>Every method throws ResourceNotFoundException (404) when the provider or offering does not
 * exist, or the offering is archived.
 */
public interface ProviderScheduleQuery {

    ProviderSchedule scheduleById(UUID providerId);

    ProviderSchedule scheduleBySlug(String slug);

    Offering activeOffering(UUID offeringId);

    /** A provider with its time zone and weekly windows. */
    record ProviderSchedule(Provider provider, WeeklyAvailability availability) {
    }
}
