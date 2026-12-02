package com.joaofsdev.scheduling.provider.application.port.out;

import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import java.util.UUID;

public interface AvailabilityRepository {

    WeeklyAvailability findByProvider(UUID providerId);

    /** Deletes the provider's current windows and stores the new ones, in the caller's transaction. */
    void replace(WeeklyAvailability availability);
}
