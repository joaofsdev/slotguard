# ADR 0002: Publish domain events through a transactional outbox

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `shared.outbox` (`OutboxWriter`, `OutboxRelay`), `booking.adapter.out.messaging`

## Context

When a booking is confirmed or cancelled, the customer must be notified, through RabbitMQ and the
notification module. The notice must not be lost, and must never announce a booking that does not
exist.

Saving the booking (PostgreSQL) and publishing the message (RabbitMQ) are writes to two systems,
and no transaction spans both:

- *Publish inside the transaction, before the commit*: if the commit then fails, a notification goes
  out for a booking that was rolled back.
- *Publish after the commit*: if the process dies or the broker is down between the two, the
  notification is lost. And a broker outage would make every booking slower or fail.

## Decision

Transactional outbox:

1. The booking transaction also inserts a row into `outbox_event`: event type, aggregate id and a
   JSON payload with ids and times only (no personal data). Order inside the transaction: advisory
   lock → booking `INSERT` → outbox `INSERT`. `OutboxWriter` uses `Propagation.MANDATORY`, so it
   cannot run outside a business transaction. Nothing talks to RabbitMQ here.
2. A relay (`@Scheduled`, every second) selects pending rows with
   `FOR UPDATE SKIP LOCKED LIMIT 50`, publishes each one with **publisher confirms** and
   `mandatory` routing, and sets `published_at` only for events the broker acknowledged and routed.
   Failures stay pending and are retried on the next run; `attempts` counts tries.
3. The message id is the outbox id, so consumers can deduplicate (ADR 0003).

Why `FOR UPDATE SKIP LOCKED` is safe with several instances: the row lock, held until the relay's
transaction ends, is what stops two relays from publishing the same row. `SKIP LOCKED` makes the
other relays skip locked rows instead of waiting for them, so instances share the work in parallel.
Proven by `OutboxRelayConcurrencyIntegrationTest`: 4 relays, 200 events → 200 messages, each row
attempted once. Without the lock: 800 messages.

## Consequences

- A booking succeeds even when RabbitMQ is down; its event waits in the table
  (`BrokerOutageIntegrationTest`, broker cut with Toxiproxy).
- Delivery is **at least once**: a crash after the broker's ack and before the relay's commit
  publishes the event again. Consumers must be idempotent.
- Latency: a notification leaves up to one relay interval (1 s) after the booking.
- **An exception to the rule "no network calls inside a database transaction"** (CLAUDE.md). The
  relay publishes, and waits for the broker's confirms, while its transaction holds the row locks.
  This is on purpose. The locks are what keep other relays off these rows until `published_at` is
  written. Committing before publishing would release them, and another relay could publish the
  same events again.

  The cost is bounded: one batch of 50 and a 5 s confirm timeout. The locks block nobody else:
  booking transactions only insert new rows, and other relays skip locked ones.
- **Ordering is best effort** (oldest first). A later event for the same booking can overtake an
  earlier one: two relays run in parallel, one event is rejected by the broker and retried on the
  next run, or an event comes back from the dead letter queue. Consumers must not rely on order:
  - every event is self-contained;
  - a consumer never lets an older event undo a newer one (for a booking, `CANCELLED` is final;
    `occurredAt` tells which event is newer).

  ADR 0003 and the README ("Events can arrive out of order") apply this to the notification consumer.
- The table grows: published rows should be deleted after some days (not implemented yet).

## Alternatives considered

- **Publish directly (before or after commit).** Loses events or announces rolled-back bookings, as
  above.
- **CDC with Debezium** (read the PostgreSQL WAL and publish changes). No polling and no relay code,
  but it adds Kafka Connect / Debezium Server to run and operate, which is a lot for one service on a
  free tier. The outbox table would still be the cleanest thing to capture; the relay can be swapped
  for CDC later without touching the booking code.
- **`LISTEN/NOTIFY` to wake the relay.** Lower latency, but notifications are lost while no
  listener is connected, so polling would still be needed. Not worth it at 1 s.
