# SlotGuard

[![CI](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml/badge.svg)](https://github.com/joaofsdev/slotguard/actions/workflows/ci.yml)

A scheduling API for independent professionals where two customers can never book the same slot,
booking confirmations are delivered reliably through a transactional outbox, and every request
can be traced end to end across the message queue.

> Work in progress. The full README (architecture, decisions, measured numbers) arrives with the final milestone.

## Run locally

Requirements: Java 21 and Docker.

```bash
cp .env.example .env              # then set JWT_SECRET (openssl rand -base64 32)
./mvnw spring-boot:run            # starts Postgres, RabbitMQ and Grafana via compose.yaml
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- RabbitMQ management (queues, dead letter queue): http://localhost:15672 (guest/guest)
- Grafana (traces in Tempo): http://localhost:3000
- Metrics: http://localhost:8080/actuator/prometheus

## Bookings

| Endpoint | Who | What it does |
|---|---|---|
| `GET /api/v1/providers/{slug}/slots?offeringId=&date=` | anyone | Free start times of one local date |
| `POST /api/v1/bookings` | CUSTOMER | Books `{offeringId, startAt}`; `201` with `Location: /api/v1/bookings/{id}` |
| `GET /api/v1/bookings/{id}` | its customer or its provider | One booking |
| `POST /api/v1/bookings/{id}/cancel` | its customer or its provider | Cancels it and frees the time |
| `GET /api/v1/providers/me/bookings?from=&to=&page=&size=` | PROVIDER | Bookings starting in `[from, to)`, oldest first |
| `GET /api/v1/customers/me/bookings?page=&size=` | CUSTOMER | Own bookings, newest first |

A booking that belongs to someone else answers `404 booking-not-found`, exactly like one that does
not exist, so trying ids reveals nothing. Pages hold at most 100 items.

- **The client sends only `startAt`.** The end comes from the offering's duration, so a booking of
  the wrong length cannot be requested. `startAt` must be one of the slots the API lists: in the
  future, on the 15-minute grid, and with the whole booking inside one availability window.
- **Offering durations are multiples of 15 minutes** (15 to 720), the same step as the grid, so
  back-to-back bookings fill a window with no unbookable gaps. Checked in the domain (`422`) and by
  the `offering_duration_step_ck` constraint.
- **Daylight saving time.** Availability is local time in the provider's zone; slots are UTC
  instants. Each window is first turned into a real interval, then cut every 15 real minutes. On the
  day clocks spring forward, the missing local hour simply has no slots. On the day they fall back,
  the repeated hour is offered twice: in New York on 2026-11-01, `localStart` is `01:00` for both
  `05:00Z` and `06:00Z`, and both can be booked. Clients should always send back `startAt` (UTC).

### 409 or 422?

- **409 Conflict:** the request is valid, but the current state of what it targets (or a concurrent
  request) prevents it. Unique values already taken, a booking's lifecycle, a lost race.
- **422 Unprocessable Content:** the request itself breaks a business rule. It fails whatever other
  bookings or accounts exist; the client has to change what it sends.

| Status | Code | When |
|---|---|---|
| 409 | `slot-already-taken` | Another confirmed booking of the provider overlaps (the `booking_no_overlap` constraint) |
| 409 | `booking-already-cancelled` | Cancelling a cancelled booking |
| 409 | `booking-already-started` | Cancelling at or after the start: the booking is now history |
| 409 | `booking-modified-concurrently` | The booking changed between read and write (`@Version`) |
| 409 | `email-already-registered`, `slug-already-taken` | Unique index |
| 409 | `data-conflict` | Any other integrity violation (fallback) |
| 503 | `temporarily-unavailable` | Booking only: a database lock was not obtained within 2 s, or a deadlock. Comes with `Retry-After: 1`; the same request may succeed |
| 422 | `start-in-the-past` | The requested start is not in the future |
| 422 | `outside-availability` | Off the 15-minute grid, or not fully inside an availability window |
| 422 | `invalid-time-range` | `to` is not after `from` |
| 422 | `invalid-offering-duration`, `invalid-offering-name`, `invalid-offering-price` | Offering rules |
| 422 | `invalid-availability-window`, `overlapping-availability` | Windows in the same request |
| 422 | `invalid-time-zone`, `invalid-slug`, `invalid-provider-name`, `invalid-customer-name` | Profile rules |
| 422 | `weak-password`, `password-too-long` | Password policy |

Two cases near the line. `booking-already-started` is 409 while `start-in-the-past` is 422: the
first targets a booking that exists and whose state moved on; the second asks for something that can
never exist. `outside-availability` is 422 even though availability is data the provider can change:
it defines what may be requested, like a menu, while the conflict case (another booking took the
time) is the 409.

## Concurrency: why the database decides who gets the slot

The obvious implementation has a race condition:

```java
if (bookingRepository.existsOverlapping(providerId, start, end)) {  // 1. check
    throw new SlotAlreadyTakenException(...);
}
bookingRepository.save(booking);                                    // 2. insert
```

Two requests can both run step 1 before either runs step 2: both see a free slot and both insert.
This is not theoretical: with exactly that code and no database constraint, 50 simultaneous
requests for one slot confirmed between 2 and 10 bookings (see [Numbers](#numbers)).

SlotGuard puts the rule in PostgreSQL instead, as an exclusion constraint:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE booking ADD CONSTRAINT booking_no_overlap
  EXCLUDE USING gist (provider_id WITH =, tstzrange(start_at, end_at, '[)') WITH &&)
  WHERE (status = 'CONFIRMED');
```

- It rejects any **overlap** for the same provider, not only equal start times: 10:00–11:00 and
  10:30–11:30 conflict, while back-to-back 10:00–11:00 and 11:00–12:00 do not (`'[)'` is half-open).
- Only `CONFIRMED` rows count, so cancelling a booking frees its time.
- The losing `INSERT` fails with SQLState `23P01`. The persistence adapter translates exactly that
  constraint into `SlotAlreadyTakenException`, which the API returns as `409` with
  `type: urn:slotguard:problem:slot-already-taken`.

### The deadlock the constraint caused on its own

The first version relied on the constraint alone, and its 50-request test passed in CI. Repeating
that test 20 times showed a problem: in 7 of the 20 repetitions the 49 losers got **HTTP 500 after
about 39 seconds** instead of an immediate 409. There was still exactly one booking: the guarantee
held, but the answer and the latency were wrong.

The cause is how PostgreSQL checks an exclusion constraint: it adds the new index entry first and
only then looks for conflicting entries. When two overlapping `INSERT`s run at the same instant, each
finds the other's uncommitted entry and waits for the other transaction to finish: a deadlock.
PostgreSQL detects it after `deadlock_timeout` (1 s) and aborts one transaction (SQLState `40P01`),
the same wait forms again among the remaining ones, and while all 10 pooled connections were stuck
in that loop the other requests gave up waiting for a connection (30 s).

The fix ([ADR 0001](docs/adr/0001-serialize-booking-inserts-per-provider.md)): before its
`INSERT`, a booking transaction takes a PostgreSQL advisory lock for that provider, held until commit:

```sql
SET LOCAL lock_timeout = '2s';
SELECT pg_advisory_xact_lock(1, hashtext(provider_id::text));  -- namespace 1 = booking inserts
```

Inserts for the same provider now run one after another, so the second `INSERT` finds the first
booking already committed and fails at once with `23P01`. Result: 20 of 20 repetitions with one
`201` and 49 `409`, in 93–172 ms for all 50 requests. Bookings of other providers never wait for
each other. The lock does not replace the constraint: without the constraint, two queued inserts
would both succeed.

No lock wait can hold a connection for long: `lock_timeout` stops any wait after 2 s. If that
happens (`55P03`), or a deadlock still occurs for some other reason (`40P01`), the API answers
`503 temporarily-unavailable` with `Retry-After: 1`, because the slot may be free and the same request
may succeed. `BookingLockFailureIntegrationTest` produces both errors for real with a second
database connection.

```mermaid
sequenceDiagram
    autonumber
    participant A as Customer A
    participant B as Customer B
    participant API as SlotGuard API
    participant DB as PostgreSQL
    A->>API: POST /bookings (Tue 10:00)
    B->>API: POST /bookings (Tue 10:00)
    API->>DB: tx 1: advisory lock (provider) - granted
    API->>DB: tx 2: advisory lock (provider) - waits
    API->>DB: tx 1: INSERT booking (A)
    DB-->>API: tx 1 COMMIT ok, lock released
    API-->>A: 201 Created
    API->>DB: tx 2: lock granted, INSERT booking (B)
    DB-->>API: tx 2 fails: 23P01 booking_no_overlap
    API-->>B: 409 slot-already-taken (ProblemDetail)
```

**Tests** (`BookingConcurrencyIntegrationTest`, Testcontainers PostgreSQL, real HTTP):
50 requests for the same slot are released together with a `CountDownLatch` → exactly one `201`,
49 `409`, one `CONFIRMED` row, repeated 5 times per build because the deadlock was a race. The same
holds for 50 requests split between two overlapping times. Two parallel cancels of one booking →
one `200`, one `409` (optimistic locking with `@Version`).

Other choices:
- *Check inside a lock, no constraint* (the same lock, then "is it free?" in Java) is correct only
  as long as every code path takes the lock. The constraint holds for any writer, including a manual
  SQL fix, so it stays the guarantee and the lock is only there to make losing fast.
- *Retry on deadlock* instead of the lock would still pay 1 s per deadlock while holding connections.
- *Optimistic locking* cannot help: the conflicting booking is a *new* row, there is no existing
  version to compare.

## Reliable messaging: outbox, relay and an idempotent consumer

When a booking is confirmed or cancelled, the customer gets a notification. It must not be lost,
must not be sent twice, and must never announce a booking that was rolled back.

```mermaid
flowchart LR
    subgraph TX["one database transaction (POST /bookings)"]
        B["INSERT booking"] --> O["INSERT outbox_event"]
    end
    O -. after commit .-> R["Outbox relay<br/>every 1 s, FOR UPDATE SKIP LOCKED"]
    R -- "publish, wait for confirm" --> X(["slotguard.events<br/>topic exchange"])
    R -- "ack → published_at" --> O
    X -- "booking.*" --> Q[["notification.booking-events"]]
    Q --> C["Consumer: INSERT processed_message<br/>ON CONFLICT DO NOTHING → send → notification_log"]
    C -- "failed 4 times" --> D[["notification.booking-events.dlq"]]
```

- **Transactional outbox** ([ADR 0002](docs/adr/0002-transactional-outbox.md)). The booking and an
  `outbox_event` row commit together; nothing is sent to RabbitMQ inside that transaction. Publishing
  before the commit could announce a booking that is then rolled back; publishing after it loses the
  event if the process dies or the broker is down. A booking succeeds even when RabbitMQ is down: the
  event waits in the table (tested by cutting the broker connection with Toxiproxy).
- **Relay.** Every second it locks up to 50 pending rows with `FOR UPDATE SKIP LOCKED`, publishes
  each one with publisher confirms (message id = outbox id), and sets `published_at` only for the
  events the broker acknowledged and routed. Why this is safe with several app instances: the row
  lock, held until the relay commits, keeps every other relay off those rows, and `SKIP LOCKED`
  makes the others take the next rows instead of waiting. 4 relays in parallel on 200 events publish
  200 messages, each row attempted once; without the lock, 800.
- **At-least-once delivery.** If the relay dies after the broker's ack but before its commit, the
  event is published again; RabbitMQ also redelivers anything not acknowledged. So the consumer is
  idempotent ([ADR 0003](docs/adr/0003-idempotent-consumer-retry-and-dlq.md)): in one transaction it
  inserts the message id into `processed_message` with `ON CONFLICT DO NOTHING`; no row inserted
  means a duplicate, acknowledged and ignored. 10 simultaneous deliveries of one message → 1
  notification.
- **Retry and dead letter queue.** A failing message is retried 4 times (waits 1 s, 2 s, 4 s), then
  rejected into `notification.booking-events.dlq` for a person to inspect.
- **No personal data in events.** Payloads carry ids and times. The consumer asks the auth module for
  the e-mail address when it sends.
- **The external effect is not transactional, and this is the risk that remains.** Sending an
  e-mail cannot be rolled back, so no database transaction can cover it. The consumer sends inside
  its transaction and acknowledges the message only after the commit:
  - *Send fails:* the transaction rolls back (including `processed_message`), the message is retried,
    and after 4 failures it waits in the dead letter queue. Nothing is lost silently.
  - *Send succeeds, then the commit fails* (database down, process killed between the two): the
    message is redelivered, is not recorded as processed, and the e-mail is sent **again**.
    - With **Resend** (the real sender here), the request carries the message id as
      `Idempotency-Key`, and Resend drops a repeat of the same key within 24 hours: the customer
      gets one e-mail.
    - With **a provider that has no idempotency key**, the customer receives the same e-mail twice.
      Nothing on our side can prevent that.

  This is a deliberate choice: a rare duplicate is better than a lost booking confirmation.

The default `NotificationSender` only writes a log line (ids, never the address). Real e-mail:
`SLOTGUARD_NOTIFICATION_SENDER=resend` and `RESEND_API_KEY`. **Not validated end to end:** the
Resend sender is tested against a local fake of Resend's HTTP API, both on its own and in a full
application context with `sender=resend` (`ProductionWiringIntegrationTest`), but no e-mail has
been sent through the real Resend service.

### Events can arrive out of order

The relay publishes oldest first, but a later event can overtake an earlier one for the same
booking:
- two app instances run their relays at the same time, and the one holding `booking.cancelled`
  publishes before the one holding `booking.confirmed`;
- the broker rejects `booking.confirmed` while accepting the `booking.cancelled` sent after it, so the
  confirmation goes out on the next relay run;
- `booking.confirmed` fails 4 times, goes to the dead letter queue, and is moved back after the
  cancellation was handled.

**How a consumer must handle it:** never assume an event's predecessor was processed, and never let
an older event undo a newer one.
- Every event is self-contained (a cancellation carries the customer, the start time and the time
  zone), so a cancellation that arrives first can be notified on its own.
- `CANCELLED` is final, and `occurredAt` says which event is newer. A consumer that keeps state per
  booking ignores a `booking.confirmed` that arrives after a `booking.cancelled` for the same booking.

**What the notification consumer does:** before sending a confirmation, it checks `notification_log`.
If the booking's cancellation was already sent, the confirmation is skipped (outcome `OUTDATED`) but
still marked processed. Otherwise the customer would get "confirmed" after "cancelled".

That check alone would be "check, then act". A confirmation handled while the cancellation is still
being sent (not yet committed) would not see it. So both run under a per-booking advisory lock
(namespace 2, 10 s `lock_timeout`): the confirmation waits for the cancellation's transaction to end,
then sees its row. Different bookings never wait for each other.

`OutOfOrderEventsIntegrationTest` holds the lock from another connection, as an in-flight
cancellation would. It shows the confirmation waiting, then skipped once the cancellation commits.
Without the lock, that test gets `SENT`.

### Known limitations

- **Tables grow without bound.** Published `outbox_event` rows and `processed_message` rows are
  never deleted. A scheduled cleanup comes in a later milestone:
  - published outbox rows older than a few days;
  - `processed_message` rows older than the longest time a message can still be redelivered.

## Observability: one trace from the request to the notification

The OpenTelemetry Java agent traces HTTP, JDBC and RabbitMQ without code changes. The outbox would
break the trace: the relay publishes later, on another thread. So the trace is saved with the event
and restored by the relay ([ADR 0004](docs/adr/0004-trace-context-through-the-outbox.md)). One booking
is one trace. This is the real span tree of a booking, from local Tempo (repeated framework spans
trimmed):

```text
POST /api/v1/bookings                                  SERVER    (agent)
├─ booking.create                                      INTERNAL  (manual: booking.id, provider.id, offering.id)
│  ├─ SELECT offering / provider / weekly_availability CLIENT
│  ├─ SELECT pg_advisory_xact_lock(...)                CLIENT
│  ├─ INSERT booking                                   CLIENT
│  ├─ INSERT outbox_event   (saves the traceparent)    CLIENT
│  └─ outbox.relay                                     INTERNAL  (manual, ~1 s later, other thread; parent restored)
│     ├─ slotguard.events publish                      PRODUCER  (agent; trace goes into the message headers)
│     │  └─ booking.confirmed process                  CONSUMER  (agent, notification module)
│     │     ├─ INSERT processed_message                CLIENT
│     │     ├─ SELECT user_account                     CLIENT
│     │     └─ INSERT notification_log                 CLIENT
│     └─ Channel.waitForConfirms                       CLIENT
└─ Transaction.commit
```

<!-- Screenshot of this trace in Grafana: docs/images/trace.png (added with the final README). -->

- **Manual spans only where the agent cannot know:** `booking.create` and `outbox.relay`. Attributes
  are ids only, never an e-mail or a name. A refused booking (409, 422) is not an error of the system:
  it gets `slotguard.problem` = its problem code (searchable with TraceQL
  `{ span.slotguard.problem = "slot-already-taken" }`). Failures (including 503) set the error status.
- **The relay's polls are not traced.** Otherwise there would be a trace every second, mostly an
  empty `SELECT`. Each poll runs under a "not sampled" context, so the agent records nothing under
  it; each event's `outbox.relay` span is still recorded, because its parent is the event's trace.
- **Logs are JSON** (Logstash field names), one object per line. With the agent attached, every line
  written inside a trace carries `trace_id` and `span_id`, so a log line leads to its trace and back.
- **Metrics** at `/actuator/prometheus`, next to the standard JVM, HTTP and pool metrics:

  | Metric | Meaning |
  |---|---|
  | `slotguard_bookings_confirmed_total` | Bookings created, counted when their transaction commits |
  | `slotguard_bookings_conflicts_total` | Bookings refused because the slot was already taken (409) |
  | `slotguard_outbox_pending` | Events not yet published. Should stay near 0; a value that keeps growing means the broker is down or the relay is stuck |

- **Configuration is environment variables only:**

  | Variable | Value |
  |---|---|
  | `OTEL_SERVICE_NAME` | `slotguard` |
  | `OTEL_EXPORTER_OTLP_ENDPOINT` | Where to send traces. Local default `http://localhost:4318` (the otel-lgtm container) |
  | `OTEL_EXPORTER_OTLP_HEADERS` | Credentials for Grafana Cloud (secret; not needed locally) |
  | `OTEL_METRICS_EXPORTER`, `OTEL_LOGS_EXPORTER` | `none`: metrics are scraped from Prometheus, logs go to stdout |
  | `OTEL_INSTRUMENTATION_SPRING_SCHEDULING_ENABLED` | `false`: keeps the relay's polls out of the traces |

  `./mvnw spring-boot:run` attaches the agent (`target/otel/opentelemetry-javaagent.jar`, version
  pinned in `pom.xml`) and sets these for local use.
- **See it locally:** start the app, make a booking, open Grafana at http://localhost:3000, then
  Explore → Tempo → TraceQL `{ name = "booking.create" }`.
- **What the build tests, and what it does not:** tests run without the agent and use an in-memory
  OpenTelemetry SDK. They prove that the `traceparent` saved with the event is the `booking.create`
  span, that `outbox.relay` is its child, that a missing or broken value starts a new trace, and that
  no attribute holds personal data. They also check the three metrics. The agent's own spans (HTTP,
  JDBC, RabbitMQ, the consumer) were checked by hand, with agent 2.34.0 and the local otel-lgtm
  stack, as shown above.
- **Remaining noise in the traces:** startup work (Flyway, schema validation, queue declarations)
  appears once per start. The connection pool's periodic connection checks
  (`HikariPool-1:housekeeper`) appear as a few tiny traces per minute. Each consumed message leaves a
  separate one-span `basic.ack` trace.

## Authentication

| Endpoint | What it does |
|---|---|
| `POST /api/v1/auth/register` | Creates an account (`PROVIDER` or `CUSTOMER`) and its profile in one transaction |
| `POST /api/v1/auth/login` | E-mail + password → access token (JWT, 15 min) + refresh token (opaque, 14 days) |
| `POST /api/v1/auth/refresh` | Refresh token → new access token + **new** refresh token (rotation) |

Send the access token as `Authorization: Bearer <token>`. Errors are RFC 7807 ProblemDetail:
401 `urn:slotguard:problem:invalid-credentials`, `invalid-refresh-token`, `refresh-token-reused`,
`unauthorized`; 403 `forbidden`; 409 `email-already-registered`, `slug-already-taken`.

Decisions that are not obvious:

- **Short JWT + opaque refresh token.** A JWT is verified without a database lookup, which keeps
  every request cheap, but it cannot be revoked before it expires. So it lives only 15 minutes.
  The refresh token is the revocable part: it is a random 256-bit value stored server-side.
- **The refresh token is stored as a SHA-256 hash, not BCrypt.** If the table leaks, the hashes
  are useless. A slow hash is unnecessary here: with 256 random bits there is nothing to guess,
  and an unsalted hash can be looked up by an index. Passwords, which have little entropy, use BCrypt.
- **Rotation with reuse detection.** Every refresh token works once. If a used token comes back,
  either the client or an attacker has a copy and the server cannot tell which one, so every token
  of that login (the *family*) is revoked and the user logs in again. Other sessions (other logins)
  are not affected. The revocation is committed even though the request fails with 401
  (`@Transactional(noRollbackFor = RefreshTokenReusedException.class)`): with the default
  rollback, the revocation would be undone.
- **Concurrent refreshes are serialized.** The token row is read with `SELECT ... FOR UPDATE`.
  Without the lock, two requests with the same token could both see it as unused and both get a
  valid new token. With the lock, the second one sees a used token and is treated as a replay.
  This is strict: a client that retries a refresh after a network timeout loses its session. A
  short grace period would be the usual relaxation if that turns out to hurt real users.
- **BCrypt runs outside the database transaction.** Hashing is slow on purpose (tens of
  milliseconds). Register and login hash first and only then open a transaction, so a pooled
  connection is not held while the CPU works.
- **Same answer, same cost, for an unknown e-mail and a wrong password.** Login compares against a
  dummy BCrypt hash when the e-mail does not exist, so response time does not reveal which e-mails
  are registered. Registration does reveal it (409), which is the usual trade-off for a sign-up form.
- **Passwords are limited to 72 bytes**, not characters: BCrypt ignores everything after byte 72,
  so longer passwords would be silently truncated.
- **Uniqueness is enforced by the database.** There is no "does this e-mail exist?" query before
  the insert (two concurrent sign-ups would both pass it). The unique index decides, and the
  persistence adapter translates that specific violation into a 409.
- **HS256 (shared secret)** because this service both issues and verifies tokens. If other services
  had to verify them, RS256 would let them hold only the public key. The key comes from the
  `JWT_SECRET` environment variable; startup fails if it is missing or shorter than 256 bits.

Not implemented (would be next for a production system): login rate limiting, a logout endpoint,
and a job that deletes expired refresh tokens.

## Known trade-offs

### Offerings: last write wins

Concurrent updates to the same offering are not detected: if two requests change it at the same
time, the one that commits last overwrites the other. The `offering` table has no `version` column
on purpose.

**Why:** only the provider who owns an offering can edit it, so a real conflict means one person
editing from two tabs at once. Losing one of those edits is acceptable, and nothing else depends on
the offering's details at that moment. Optimistic locking is kept where a lost update would cause
harm: the `booking` table has a `version` column, so a cancellation cannot silently overwrite a
concurrent change.

**If this ever needs to change:** add a `version bigint NOT NULL DEFAULT 0` column in a new Flyway
migration, map it with `@Version` on the JPA entity, return it to clients (as an `ETag` or a field)
and require it on `PUT`. A stale version then raises `OptimisticLockingFailureException`, which
the persistence adapter translates into a `ConflictException`: HTTP 409 with a ProblemDetail, so
the client can reload and retry.

## Numbers

Measured on the development machine (Windows 11, Docker Desktop, PostgreSQL 16 in Testcontainers,
HikariCP pool of 10 connections) on 2026-12-02. Load numbers (k6) come with the deploy milestone.

### Double booking: 50 simultaneous requests for one slot

| Code | `booking_no_overlap` | Confirmed bookings for the slot | Responses |
|---|---|---|---|
| `if (free) insert` | dropped | **2, 7, 8** (3 runs) | one `201` per confirmed booking, `409` for the rest |
| `if (free) insert` | present | **1** (3 runs) | 1 × `201`, 49 × `409` |
| SlotGuard (no `if`) | present | **1** (every run) | 1 × `201`, 49 × `409` |

Without the constraint the count changes from run to run (earlier runs during development gave 5,
6, 7 and 10), because it depends on how many checks run before the first commit. It can never go
above the pool size: a new transaction only gets a connection after another one has finished, and
in this experiment that means a booking is already committed and visible to its check.

Reproduce (prints lines starting with `[experiment]`):

```bash
./mvnw test -Dtest=DoubleBookingExperimentTest -Dslotguard.experiments=true
```

`DoubleBookingExperimentTest` swaps the booking repository for one that checks before inserting
(a test bean; the HTTP, service and transaction path is the production one) and drops the
constraint for the first scenario. It runs in its own Spring context and PostgreSQL container and is
skipped by `./mvnw verify`, because it asserts that a race happens.

### Deadlocks: constraint alone vs. constraint + advisory lock

The official 50-request test, repeated 20 times in one JVM:

| Version | Outcome of the 20 repetitions | Time for the 50 requests |
|---|---|---|
| Constraint only | 13 × (1 `201`, 49 `409`); **7 × (1 `201`, 49 `500`)** | 65–93 ms; the failures ~39 s |
| Constraint + per-provider advisory lock | 20 × (1 `201`, 49 `409`) | 93–172 ms |

Reproduce the first row by removing the `lockBookingsOfProvider` call in
`BookingPersistenceAdapter.insert` and raising `@RepeatedTest(5)` to 20 in
`BookingConcurrencyIntegrationTest`.

## Tests

```bash
./mvnw verify                     # unit, architecture (ArchUnit) and integration tests (Testcontainers)
```

The 2 skipped tests are the opt-in experiment described in [Numbers](#numbers).
