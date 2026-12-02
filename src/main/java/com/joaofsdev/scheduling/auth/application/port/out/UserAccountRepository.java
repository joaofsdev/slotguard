package com.joaofsdev.scheduling.auth.application.port.out;

import com.joaofsdev.scheduling.auth.domain.UserAccount;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository {

    /** @param normalizedEmail already trimmed and lower-cased (see UserAccount.normalizeEmail) */
    Optional<UserAccount> findByEmail(String normalizedEmail);

    Optional<UserAccount> findById(UUID id);

    /** Throws ConflictException("email-already-registered") if the e-mail is in use. */
    void insert(UserAccount account);
}
