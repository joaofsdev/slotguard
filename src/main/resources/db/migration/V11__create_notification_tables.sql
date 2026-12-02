-- Idempotent consumer: one row per message already handled. The consumer inserts here with
-- ON CONFLICT DO NOTHING in the same transaction as its work; "0 rows inserted" means the message
-- is a duplicate (RabbitMQ delivers at least once) and is acknowledged without doing anything.
CREATE TABLE processed_message (
    message_id   uuid        PRIMARY KEY,
    processed_at timestamptz NOT NULL
);

-- What was sent, for auditing and for the tests. No UNIQUE on message_id on purpose: the proof that
-- duplicates are ignored is processed_message, and this table shows whether that proof holds.
-- No foreign keys to booking or customer: the notification module owns its data.
CREATE TABLE notification_log (
    id          uuid        PRIMARY KEY,
    message_id  uuid        NOT NULL,
    booking_id  uuid        NOT NULL,
    customer_id uuid        NOT NULL,
    type        varchar(50) NOT NULL,
    channel     varchar(20) NOT NULL, -- 'log' or 'email'
    sent_at     timestamptz NOT NULL,
    CONSTRAINT notification_log_type_ck CHECK (type IN ('BOOKING_CONFIRMED', 'BOOKING_CANCELLED'))
);

CREATE INDEX notification_log_booking_idx ON notification_log (booking_id);
