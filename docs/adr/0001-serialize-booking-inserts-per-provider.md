# ADR 0001: Serialize booking inserts per provider with an advisory lock

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `BookingPersistenceAdapter.insert`, `AdvisoryLockNamespaces.BOOKING_INSERT`

## Context

Double booking is prevented by an exclusion constraint on `booking`:

```sql
EXCLUDE USING gist (provider_id WITH =, tstzrange(start_at, end_at, '[)') WITH &&)
WHERE (status = 'CONFIRMED')
```

This guarantee held in every test: never more than one confirmed booking per slot. But repeating
the test that sends 50 simultaneous requests for one slot 20 times showed that in **7 of 20 runs
the 49 losing requests got HTTP 500 after about 39 seconds**, instead of an immediate 409.

The cause is how PostgreSQL enforces an exclusion constraint. Unlike a unique B-tree index, it
**inserts the new index entry first and then searches the index for conflicting entries**. If a
conflicting entry belongs to a transaction that has not finished, it waits for that transaction.
When two overlapping `INSERT`s run at the same instant, each finds the other's uncommitted entry and
waits for the other:

```
tx A: insert entry A ─┐                ┌─ finds B (in progress) → waits for B
tx B: insert entry B ─┘                └─ finds A (in progress) → waits for A   ⇒ deadlock
```

PostgreSQL detects the cycle after `deadlock_timeout` (1 s) and aborts one transaction with SQLState
`40P01`. The survivors then wait on each other again, so with 10 pooled connections all inside that
loop the remaining requests also timed out waiting for a connection (30 s). The application mapped
neither error, hence the 500s.

## Decision

Before inserting a booking, the transaction takes a **transaction-scoped advisory lock for the
booking's provider**, and only then runs the `INSERT`:

```sql
SET LOCAL lock_timeout = '2s';
SELECT pg_advisory_xact_lock(1 /* BOOKING_INSERT */, hashtext(provider_id::text));
INSERT INTO booking ...;      -- the exclusion constraint still decides
-- M4: INSERT INTO outbox ... (same transaction, after the booking)
```

- The lock is released automatically at commit or rollback; there is no unlock call to forget.
- Inserts for the same provider now run one at a time. The second `INSERT` finds the first booking
  already **committed** and fails at once with `23P01`, which becomes `409 slot-already-taken`.
- The two-key form `(namespace, key)` keeps this lock apart from any other advisory lock the
  application adds later (namespaces are listed in `AdvisoryLockNamespaces` and in CLAUDE.md).
- `lock_timeout = 2s` bounds every lock wait in the transaction. If the lock is not obtained in time
  (`55P03`), or a deadlock still happens for another reason (`40P01`), the API answers
  `503 temporarily-unavailable` with `Retry-After: 1`: the slot may well be free, the database was
  only busy. A connection is never held for more than about 2 s waiting for a lock.

The constraint remains **the** guarantee. The lock only decides the order in which conflicting
inserts reach the constraint, so that losing is fast and clean.

## Consequences

Positive:
- 20 of 20 runs of the 50-request test: one `201`, 49 `409`, 93–172 ms for all 50 requests.
- Losers get a meaningful answer (`409`, or `503` with `Retry-After`) instead of a 500.
- Bookings for **different providers never wait for each other**: their lock keys differ.

Negative (the trade-off):
- **Bookings of the same provider are serialized**, even for unrelated times (Tuesday 10:00 and
  Friday 15:00 queue behind each other). The lock is held only from the `INSERT` to the commit, a
  few milliseconds, and one provider receives few bookings per minute, so this costs nothing
  measurable here. A provider with thousands of simultaneous bookings would need a finer key (for
  example per provider and day), at the cost of handling bookings that cross midnight.
- Two providers whose ids share a 32-bit `hashtext` value also queue behind each other. That only
  adds a short wait and never breaks correctness.
- Every code path that inserts bookings must take the lock to get the fast path. Forgetting it
  cannot cause a double booking (the constraint still holds); it brings back the slow failure, now
  bounded by `lock_timeout` and answered with `503`.

## Alternatives considered

- **Constraint only, map `40P01` to `409`.** Still costs 1 s per deadlock while holding pooled
  connections; under load this exhausts the pool. Rejected.
- **Retry the transaction on deadlock.** Same 1 s cost per deadlock, plus retries that rejoin the
  contention. Rejected.
- **`SELECT ... FOR UPDATE` on the provider row.** Also serializes per provider, but conflicts
  with other users of that row (the availability replace locks it, and the foreign-key checks of
  every booking insert take a `FOR KEY SHARE` lock on it), and ties the booking module to the
  provider module's table. An advisory lock locks nothing but a number owned by the booking module.
- **Check-then-insert inside the lock, without the constraint.** Correct only while every writer
  takes the lock; a manual SQL fix or a future code path could double book. Rejected: the database
  constraint stays the guarantee.
- **`SERIALIZABLE` isolation.** Would turn conflicts into `40001` serialization failures that must
  be retried, for every booking transaction. More moving parts for the same result.

## How to reproduce

- The deadlocks: remove the `lockBookingsOfProvider` call in `BookingPersistenceAdapter.insert`
  and raise `@RepeatedTest(5)` to 20 in `BookingConcurrencyIntegrationTest`.
- The 503 paths: `BookingLockFailureIntegrationTest` produces a real lock timeout and a real
  deadlock with a second connection.
