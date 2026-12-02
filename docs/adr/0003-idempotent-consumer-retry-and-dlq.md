# ADR 0003: Idempotent consumer, in-consumer retry and a dead letter queue

- **Status:** Accepted
- **Date:** 2026-12-02
- **Code:** `notification` module (`BookingNotificationService`, `BookingEventListener`, `NotificationQueues`)

## Context

The outbox (ADR 0002) delivers every event at least once, and RabbitMQ redelivers any message that
was not acknowledged. So the notification consumer will sometimes receive the same message twice,
and must send one notification. Some messages will also fail: the e-mail provider is down, or the
message itself is bad.

## Decision

**Deduplicate in the consumer, by message id, in the database.** One transaction:

```sql
INSERT INTO processed_message (message_id, processed_at) VALUES (?, ?) ON CONFLICT DO NOTHING;
-- 0 rows: duplicate → return, the listener acks it
-- 1 row:  send the notification, INSERT INTO notification_log, commit, then ack
```

If the send throws, the transaction rolls back, including the `processed_message` row, so the
retry is not mistaken for a duplicate. Two simultaneous deliveries: the second `INSERT` waits on the
primary key for the first transaction, then inserts nothing
(`IdempotentConsumerConcurrencyIntegrationTest`: 10 parallel deliveries → 1 notification).

**Retry inside the consumer, then dead-letter.** Spring AMQP stateless retry: 4 attempts (waits 1 s,
2 s, 4 s); after the last one the message is rejected without requeue and the queue's dead letter
exchange moves it to `notification.booking-events.dlq`, where it waits for a person.

**No personal data in messages.** The payload has the customer id; the consumer asks the auth
module (`UserContactQuery`) for the e-mail at sending time.

## Consequences

- **An exception to the rule "no network calls inside a database transaction"** (CLAUDE.md). The
  send (an HTTP call, for real e-mail) happens inside the transaction that records the message as
  processed. If it ran after the commit, a failed send would be lost: the message would already be
  marked processed and acknowledged, so the retry would see a duplicate and skip it. The cost: a
  database connection is held during the call, so the HTTP client has short timeouts (2 s to
  connect, 5 s to read).
- **The risk that remains:** the e-mail is sent and then the commit fails (database down, process
  killed). The message is redelivered, is not recorded as processed, and the e-mail goes out again.
  With Resend, the `Idempotency-Key` header (the message id) makes the provider drop that copy for
  24 h. With a provider without idempotency keys, the customer can get the same e-mail twice. We
  accept a rare duplicate over a lost confirmation.
- Stateless retry blocks the consumer thread during the waits (up to 7 s per failing message), and
  the waits do not survive a restart. Fine at this volume.
- **Events can arrive out of order** (ADR 0002). Deduplication does not help here: the two events
  have different ids. The consumer must not let an older event undo a newer one. A confirmation is
  skipped (`OUTDATED`) when the booking's cancellation was already sent (`notification_log` has
  it).

  The check runs under a per-booking advisory lock (namespace 2, `lock_timeout` 10 s) taken at the
  start of the consumer's transaction, so a confirmation cannot slip past a cancellation that is
  still being sent: it waits for that transaction and then sees it. The cost: notifications of the
  same booking are handled one at a time. Those of different bookings still run in parallel.
- `processed_message` grows by one row per message; rows older than the broker's maximum
  redelivery window could be deleted (not implemented yet).

## Alternatives considered

- **Unique constraint on `notification_log` only.** Works for this one effect, but every new
  consumer would need its own unique key; `processed_message` is one rule for all consumers.
- **Retry with TTL "wait" queues** (message goes to a delay queue, then back). Does not block the
  consumer and survives restarts, but needs more queues and headers to explain and operate.
- **Exactly-once delivery** does not exist across a database, a broker and an e-mail provider;
  at-least-once plus idempotency is the standard way to get "effectively once".
