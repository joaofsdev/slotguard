package com.joaofsdev.scheduling.auth.adapter.out.persistence;

import com.joaofsdev.scheduling.auth.application.port.out.UserAccountRepository;
import com.joaofsdev.scheduling.auth.domain.UserAccount;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import com.joaofsdev.scheduling.shared.persistence.ConstraintViolations;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Component
class UserAccountPersistenceAdapter implements UserAccountRepository {

    private static final String EMAIL_UNIQUE = "user_account_email_uk";

    private final UserAccountJpaRepository repository;

    UserAccountPersistenceAdapter(UserAccountJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<UserAccount> findByEmail(String normalizedEmail) {
        return repository.findByNormalizedEmail(normalizedEmail).map(UserAccountJpaEntity::toDomain);
    }

    @Override
    public Optional<UserAccount> findById(UUID id) {
        return repository.findById(id).map(UserAccountJpaEntity::toDomain);
    }

    /**
     * No "does this e-mail exist?" query first: two concurrent registrations would both see "no"
     * and both insert. The unique index decides; saveAndFlush makes it decide here, so the
     * violation can be translated into a 409.
     */
    @Override
    public void insert(UserAccount account) {
        try {
            repository.saveAndFlush(UserAccountJpaEntity.fromDomain(account));
        } catch (DataIntegrityViolationException ex) {
            if (ConstraintViolations.isViolationOf(ex, EMAIL_UNIQUE)) {
                throw new ConflictException("email-already-registered", "This e-mail is already registered");
            }
            throw ex;
        }
    }
}
