package com.joaofsdev.scheduling.provider.application.port.in;

import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import java.util.List;
import java.util.UUID;

/** Read and replace a provider's weekly working windows. */
public interface ManageAvailabilityUseCase {

    WeeklyAvailability get(UUID providerId);

    /** Replaces every window at once: the new list is the complete weekly schedule. */
    WeeklyAvailability replace(UUID providerId, List<AvailabilityWindow> windows);
}
