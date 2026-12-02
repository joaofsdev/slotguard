package com.joaofsdev.scheduling.shared.error;

import java.time.Duration;
import java.util.Objects;

/**
 * The request could not be served right now for a transient reason (a database lock could not be
 * obtained in time), but the same request is expected to work if sent again a little later.
 * Mapped to 503 with a Retry-After header.
 *
 * <p>Not a business rule like the other subclasses, but it shares their shape: a stable code that
 * becomes {@code urn:slotguard:problem:temporarily-unavailable}.
 */
public class TemporarilyUnavailableException extends DomainException {

    public static final String CODE = "temporarily-unavailable";

    private final Duration retryAfter;

    public TemporarilyUnavailableException(String message, Duration retryAfter, Throwable cause) {
        super(CODE, message);
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter");
        initCause(cause);
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
