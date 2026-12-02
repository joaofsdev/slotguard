package com.joaofsdev.scheduling.customer.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.util.Objects;
import java.util.UUID;

/** Someone who books slots. The id is the user account id; the e-mail belongs to the account. */
public record Customer(UUID id, String name) {

    public Customer {
        Objects.requireNonNull(id, "id");
        if (name == null || name.isBlank() || name.length() > 120) {
            throw new BusinessRuleException("invalid-customer-name", "Name must have between 1 and 120 characters");
        }
        name = name.strip();
    }
}
