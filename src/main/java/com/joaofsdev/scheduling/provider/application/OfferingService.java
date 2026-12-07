package com.joaofsdev.scheduling.provider.application;

import com.joaofsdev.scheduling.provider.application.port.in.BrowseOfferingsQuery;
import com.joaofsdev.scheduling.provider.application.port.in.ManageOfferingsUseCase;
import com.joaofsdev.scheduling.provider.application.port.out.OfferingRepository;
import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.provider.domain.Provider;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Offerings: the provider's own management, and the public catalogue customers browse. */
@Service
public class OfferingService implements ManageOfferingsUseCase, BrowseOfferingsQuery {

    /** Alphabetical, ignoring case; the id breaks ties so the order is always the same. */
    private static final Comparator<Offering> BY_NAME = Comparator
            .comparing(Offering::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Offering::id);

    private final ProviderRepository providers;
    private final OfferingRepository offerings;
    private final Clock clock;

    public OfferingService(ProviderRepository providers, OfferingRepository offerings, Clock clock) {
        this.providers = providers;
        this.offerings = offerings;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Offering> listActive(UUID providerId) {
        requireProvider(providerId);
        return offerings.findActiveByProvider(providerId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Offering> activeOfferingsOf(String slug) {
        Provider provider = providers.findBySlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Provider", slug));
        return offerings.findActiveByProvider(provider.id()).stream().sorted(BY_NAME).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Offering get(UUID providerId, UUID offeringId) {
        return loadOwned(providerId, offeringId);
    }

    @Override
    @Transactional
    public Offering create(CreateOfferingCommand command) {
        requireProvider(command.providerId());
        Offering offering = Offering.create(command.providerId(), command.name(), command.durationMinutes(),
                command.price(), clock.instant());
        offerings.save(offering);
        return offering;
    }

    @Override
    @Transactional
    public Offering update(UpdateOfferingCommand command) {
        Offering offering = loadOwned(command.providerId(), command.offeringId());
        offering.changeDetails(command.name(), command.durationMinutes(), command.price());
        offerings.save(offering);
        return offering;
    }

    @Override
    @Transactional
    public void archive(UUID providerId, UUID offeringId) {
        Offering offering = loadOwned(providerId, offeringId);
        offering.archive(clock.instant());
        offerings.save(offering);
    }

    /**
     * Another provider's offering answers 404, not 403: under /providers/me/offerings it is simply
     * not part of the caller's collection, and a 403 would confirm that the id exists.
     */
    private Offering loadOwned(UUID providerId, UUID offeringId) {
        return offerings.findActiveById(offeringId)
                .filter(offering -> offering.belongsTo(providerId))
                .orElseThrow(() -> new ResourceNotFoundException("Offering", offeringId));
    }

    private void requireProvider(UUID providerId) {
        if (providers.findById(providerId).isEmpty()) {
            throw new ResourceNotFoundException("Provider", providerId);
        }
    }
}
