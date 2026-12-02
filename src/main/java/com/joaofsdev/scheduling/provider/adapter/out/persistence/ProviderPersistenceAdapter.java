package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.Provider;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import com.joaofsdev.scheduling.shared.persistence.ConstraintViolations;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class ProviderPersistenceAdapter implements ProviderRepository {

    private static final String SLUG_UNIQUE = "provider_slug_uk";

    private final ProviderJpaRepository repository;

    ProviderPersistenceAdapter(ProviderJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Provider> findById(UUID id) {
        return repository.findById(id).map(ProviderJpaEntity::toDomain);
    }

    @Override
    public Optional<Provider> findBySlug(String slug) {
        return repository.findBySlug(slug).map(ProviderJpaEntity::toDomain);
    }

    @Override
    public Optional<Provider> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(ProviderJpaEntity::toDomain);
    }

    /**
     * saveAndFlush sends the INSERT now instead of at commit, so a constraint violation surfaces
     * here, where it can be translated, and not later in the commit with no context.
     */
    @Override
    public void insert(Provider provider) {
        try {
            repository.saveAndFlush(ProviderJpaEntity.fromDomain(provider));
        } catch (DataIntegrityViolationException ex) {
            if (ConstraintViolations.isViolationOf(ex, SLUG_UNIQUE)) {
                throw new ConflictException("slug-already-taken",
                        "Slug '%s' is already taken".formatted(provider.slug()));
            }
            throw ex;
        }
    }
}
