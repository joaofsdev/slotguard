package com.joaofsdev.scheduling.shared.error;

/**
 * Base class for errors raised by business rules. Plain Java on purpose: domain code throws these
 * without knowing about HTTP. The web layer (GlobalExceptionHandler) decides the status code.
 *
 * <p>{@code code} is a stable, machine-readable identifier (e.g. "slot-already-taken") that ends up
 * in the ProblemDetail "type" URI, so clients can branch on it without parsing messages.
 */
public abstract class DomainException extends RuntimeException {

    private final String code;

    protected DomainException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
