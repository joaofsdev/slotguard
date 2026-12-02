package com.joaofsdev.scheduling.provider.application;

import com.joaofsdev.scheduling.provider.application.port.in.ManageAvailabilityUseCase;
import com.joaofsdev.scheduling.provider.application.port.out.AvailabilityRepository;
import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AvailabilityService implements ManageAvailabilityUseCase {

    private final ProviderRepository providers;
    private final AvailabilityRepository availability;

    public AvailabilityService(ProviderRepository providers, AvailabilityRepository availability) {
        this.providers = providers;
        this.availability = availability;
    }

    @Override
    @Transactional(readOnly = true)
    public WeeklyAvailability get(UUID providerId) {
        requireProvider(providerId);
        return availability.findByProvider(providerId);
    }

    @Override
    @Transactional
    public WeeklyAvailability replace(UUID providerId, List<AvailabilityWindow> windows) {
        // The constructor rejects overlapping windows before anything touches the database.
        WeeklyAvailability weekly = new WeeklyAvailability(providerId, windows);
        // Why lock: replace is "delete all, insert new". Without the lock, two concurrent replaces
        // both delete the old rows, and the second DELETE cannot see the rows the first one just
        // inserted (READ COMMITTED snapshot). Both inserts survive and the schedule becomes the
        // union of the two requests. Locking the provider row makes replaces of the same provider
        // run one after the other; different providers are not affected.
        if (providers.findByIdForUpdate(providerId).isEmpty()) {
            throw new ResourceNotFoundException("Provider", providerId);
        }
        availability.replace(weekly);
        return weekly;
    }

    private void requireProvider(UUID providerId) {
        if (providers.findById(providerId).isEmpty()) {
            throw new ResourceNotFoundException("Provider", providerId);
        }
    }
}
