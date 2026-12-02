package com.joaofsdev.scheduling.shared.persistence;

import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Tells which database constraint rejected a write, so a persistence adapter can turn exactly
 * that violation into a domain exception (e.g. a duplicate e-mail into a 409) and let any other
 * violation keep propagating.
 *
 * <p>This is how uniqueness and non-overlap are enforced in this project: no "check, then insert"
 * in Java (two concurrent requests would both pass the check). The write is attempted and the
 * database decides.
 *
 * <p>How it identifies the constraint: it looks for the JDBC SQLException in the cause chain and
 * checks that it is an integrity violation (SQLState class 23) whose message names the constraint.
 * PostgreSQL always quotes the constraint name in that message, e.g.
 * {@code conflicting key value violates exclusion constraint "booking_no_overlap"}. This works for
 * every kind of constraint: unique (23505), foreign key (23503), check (23514) and exclusion (23P01).
 */
public final class ConstraintViolations {

    private static final String INTEGRITY_VIOLATION_CLASS = "23";

    private ConstraintViolations() {
    }

    public static boolean isViolationOf(DataIntegrityViolationException ex, String constraintName) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && sql.getSQLState() != null
                    && sql.getSQLState().startsWith(INTEGRITY_VIOLATION_CLASS)) {
                return sql.getMessage() != null && sql.getMessage().contains('"' + constraintName + '"');
            }
        }
        return false;
    }
}
