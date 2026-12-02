package com.joaofsdev.scheduling.shared.persistence;

/**
 * Registry of PostgreSQL advisory lock namespaces. Every advisory lock in SlotGuard uses the
 * two-key form {@code pg_advisory_xact_lock(namespace, key)}: the first key says what kind of thing
 * is locked, the second which one (usually {@code hashtext(id::text)}). Two features can then never
 * block each other by accident because their ids happen to hash to the same number.
 *
 * <p>Add new namespaces here, never reuse a number, and list them in CLAUDE.md.
 * (The one-key bigint form lives in a separate key space in PostgreSQL, so it cannot clash either.)
 */
public final class AdvisoryLockNamespaces {

    /** Booking inserts of one provider; key = hashtext(provider_id::text). See ADR 0001. */
    public static final int BOOKING_INSERT = 1;

    /** Notifications of one booking; key = hashtext(booking_id::text). See BookingNotificationService. */
    public static final int BOOKING_NOTIFICATION = 2;

    private AdvisoryLockNamespaces() {
    }
}
