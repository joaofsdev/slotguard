package com.joaofsdev.scheduling.shared.persistence;

import java.sql.SQLException;
import java.util.Set;

/**
 * Recognizes PostgreSQL errors that mean "a lock could not be obtained", as opposed to errors in the
 * request or in the code. Both are transient: the same statement can succeed on a retry.
 *
 * <ul>
 *   <li>40P01 deadlock_detected: two transactions waited for each other and PostgreSQL aborted one.</li>
 *   <li>55P03 lock_not_available: a lock wait exceeded {@code lock_timeout}.</li>
 * </ul>
 *
 * <p>The SQLState is read from the SQLException in the cause chain instead of relying on which
 * Spring or Hibernate exception class wraps it, because that mapping differs between the two codes.
 */
public final class LockFailures {

    static final Set<String> LOCK_SQL_STATES = Set.of("40P01", "55P03");

    private LockFailures() {
    }

    public static boolean isLockFailure(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && LOCK_SQL_STATES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
