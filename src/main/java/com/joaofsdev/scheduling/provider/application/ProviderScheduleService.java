package com.joaofsdev.scheduling.provider.application;

import com.joaofsdev.scheduling.provider.application.port.in.ProviderScheduleQuery;
import com.joaofsdev.scheduling.provider.application.port.out.AvailabilityRepository;
import com.joaofsdev.scheduling.provider.application.port.out.OfferingRepository;
import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.provider.domain.Provider;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProviderScheduleService implements ProviderScheduleQuery {

    private final ProviderRepository providers;
    private final OfferingRepository offerings;
    private final AvailabilityRepository availability;

    public ProviderScheduleService(ProviderRepository providers, OfferingRepository offerings,
                                   AvailabilityRepository availability) {
        this.providers = providers;
        this.offerings = offerings;
        this.availability = availability;
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderSchedule scheduleById(UUID providerId) {
        Provider provider = providers.findById(providerId)
                .orElseThrow(() -> new ResourceNotFoundException("Provider", providerId));
        return new ProviderSchedule(provider, availability.findByProvider(providerId));
    }

    @Override
    @Transactional(readOnly = true)
    public ProviderSchedule scheduleBySlug(String slug) {
        Provider provider = providers.findBySlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Provider", slug));
        return new ProviderSchedule(provider, availability.findByProvider(provider.id()));
    }

    @Override
    @Transactional(readOnly = true)
    public Offering activeOffering(UUID offeringId) {
        return offerings.findActiveById(offeringId)
                .orElseThrow(() -> new ResourceNotFoundException("Offering", offeringId));
    }
}
