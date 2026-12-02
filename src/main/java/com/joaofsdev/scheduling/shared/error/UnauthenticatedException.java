package com.joaofsdev.scheduling.shared.error;

/**
 * The caller could not be authenticated: wrong credentials, or an invalid refresh token.
 * Mapped to 401. Messages are deliberately generic so they do not reveal which part was wrong.
 */
public class UnauthenticatedException extends DomainException {

    public UnauthenticatedException(String code, String message) {
        super(code, message);
    }
}
