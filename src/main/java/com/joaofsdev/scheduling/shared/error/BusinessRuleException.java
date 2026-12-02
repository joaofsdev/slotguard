package com.joaofsdev.scheduling.shared.error;

/**
 * The request is well-formed but breaks a business rule (e.g. overlapping availability windows).
 * Mapped to 422: syntactically valid input that cannot be processed.
 */
public class BusinessRuleException extends DomainException {

    public BusinessRuleException(String code, String message) {
        super(code, message);
    }
}
