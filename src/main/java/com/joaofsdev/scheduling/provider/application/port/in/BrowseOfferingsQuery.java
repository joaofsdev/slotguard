package com.joaofsdev.scheduling.provider.application.port.in;

import com.joaofsdev.scheduling.provider.domain.Offering;
import java.util.List;

/** A provider's public catalogue: what a customer can book. Needs no authentication. */
public interface BrowseOfferingsQuery {

    /**
     * Active offerings of the provider with this slug, ordered by name. Archived ones are left out.
     * Throws ResourceNotFoundException (404 provider-not-found) when no provider has the slug.
     */
    List<Offering> activeOfferingsOf(String slug);
}
