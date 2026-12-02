package com.joaofsdev.scheduling.customer.application.port.in;

import java.util.UUID;

/** Creates the profile of a newly registered customer, inside the registration transaction. */
public interface CreateCustomerProfileUseCase {

    /** @param id the user account id, reused as the customer id */
    void create(UUID id, String name);
}
