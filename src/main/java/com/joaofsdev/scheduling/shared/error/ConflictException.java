package com.joaofsdev.scheduling.shared.error;

/** The request conflicts with the current state of a resource. Mapped to 409. */
public class ConflictException extends DomainException {

    public ConflictException(String code, String message) {
        super(code, message);
    }
}
