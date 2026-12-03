# ADR 0005: Prevent double booking with an exclusion constraint, not with application locks

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `V8__create_booking.sql` (`booking_no_overlap`), `BookingPersistenceAdapter`, `BookingService`

## Context

The core promise of the product: two customers can never hold overlapping bookings with the same
provider. Requests arrive concurrently, the API may run as several instances, and data can also be
written outside the API (a migration, a manual fix).

The obvious code, "is the time free? then insert", is a race: two transactions can both pass the
check before either inserts. With that code and no database rule, 50 simultaneous requests for one
slot confirmed between 2 and 10 bookings (README, "Numbers").

## Decision

The database decides. `booking` has an exclusion constraint:

```sql
CONSTRAINT booking_no_overlap EXCLUDE USING gist (
    provider_id WITH =,
    tstzrange(start_at, end_at, '[)') WITH &&
) WHERE (status = 'CONFIRMED')
```

- It rejects any overlap for the same provider, not only equal start times; `'[)'` lets
  back-to-back bookings touch. Only `CONFIRMED` rows count, so a cancellation frees the time.
- The service inserts without checking first. The adapter translates SQLState `23P01` on exactly
  this constraint into `SlotAlreadyTakenException` (409 `slot-already-taken`).
- A per-provider advisory lock before the insert (ADR 0001) is added only to avoid deadlocks between
  simultaneous overlapping inserts. It makes losing fast; the constraint stays the guarantee.

## Consequences

- The rule holds for every writer and every number of instances, because it lives in the one place
  all writes go through.
- 50 simultaneous requests for one slot: exactly one `201` and 49 `409`, in every run
  (`BookingConcurrencyIntegrationTest`, repeated 5 times per build).
- The rule is PostgreSQL-specific (`btree_gist`, `EXCLUDE`). Moving to another database would
  need another mechanism. Acceptable: PostgreSQL is a deliberate choice of this project.
- Tests must run on real PostgreSQL (Testcontainers); H2 has no exclusion constraints.
- A more complex rule (for example "at most 3 overlapping bookings per provider") cannot be an
  exclusion constraint; it would need the serialized check described below.

## Alternatives considered

- **Pessimistic lock in the application** (`SELECT ... FOR UPDATE` on the provider row, or an
  advisory lock, then "is it free?" in Java, then insert). Correct only as long as every code path
  takes the lock first. Any writer that forgets it, or writes in SQL directly, can double-book.
  It also serializes all bookings of a provider for the whole check, not only the insert.
- **Optimistic locking (`@Version`).** Does not apply: the conflicting booking is a *new* row, so
  there is no existing version to compare. A version on the provider row would turn every booking
  into an update of that row and every concurrent booking of the provider into a retry, even for
  times that do not overlap.
- **`SERIALIZABLE` isolation.** Would detect the race, but aborts with `40001` and needs a retry
  loop around every booking. It also costs every transaction that touches those tables, and the
  guarantee depends on every writer using that isolation level.
- **A unique index on `(provider_id, start_at)`.** Only catches equal start times, not overlaps of
  bookings with different durations.
