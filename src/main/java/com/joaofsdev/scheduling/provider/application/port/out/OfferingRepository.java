package com.joaofsdev.scheduling.provider.application.port.out;

import com.joaofsdev.scheduling.provider.domain.Offering;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OfferingRepository {

    /** Archived offerings are treated as gone: they cannot be read, changed or booked. */
    Optional<Offering> findActiveById(UUID id);

    List<Offering> findActiveByProvider(UUID providerId);

    void save(Offering offering);
}
