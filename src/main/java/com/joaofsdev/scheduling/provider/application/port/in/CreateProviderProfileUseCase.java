package com.joaofsdev.scheduling.provider.application.port.in;

import java.util.UUID;

/**
 * Creates the public profile of a newly registered provider. Called by the auth module during
 * registration, inside the registration transaction: if the profile fails (e.g. slug taken),
 * the account is rolled back too.
 */
public interface CreateProviderProfileUseCase {

    void create(CreateProviderProfileCommand command);

    /** @param id the user account id, reused as the provider id */
    record CreateProviderProfileCommand(UUID id, String name, String timeZone, String slug) {
    }
}
