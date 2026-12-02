package com.joaofsdev.scheduling.shared.persistence;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Tells which database constraint rejected a write, so a persistence adapter can turn exactly
 * that violation into a domain exception (e.g. a duplicate e-mail into a 409) and let any other
 * violation keep propagating.
 *
 * <p>This is how uniqueness is enforced in this project: no "check, then insert" in Java (two
 * concurrent requests would both pass the check). The insert is attempted and the database decides.
 */
public final class ConstraintViolations {

    private ConstraintViolations() {
    }

    public static boolean isViolationOf(DataIntegrityViolationException ex, String constraintName) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return constraintName.equalsIgnoreCase(violation.getConstraintName());
            }
        }
        return false;
    }
}
