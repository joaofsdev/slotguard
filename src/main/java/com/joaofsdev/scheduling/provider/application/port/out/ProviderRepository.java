package com.joaofsdev.scheduling.provider.application.port.out;

import com.joaofsdev.scheduling.provider.domain.Provider;
import java.util.Optional;
import java.util.UUID;

public interface ProviderRepository {

    Optional<Provider> findById(UUID id);

    Optional<Provider> findBySlug(String slug);

    /**
     * Loads the provider and locks its row (SELECT ... FOR UPDATE) until the transaction ends.
     * Used to serialize writes that replace a whole set of the provider's rows.
     */
    Optional<Provider> findByIdForUpdate(UUID id);

    /** Stores a new provider. Throws ConflictException("slug-already-taken") if the slug is in use. */
    void insert(Provider provider);
}
