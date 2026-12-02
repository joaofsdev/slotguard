-- Transactional outbox. A business change and the event that announces it are written in the same
-- transaction, so either both exist or neither does. The relay publishes pending rows to RabbitMQ
-- later, outside that transaction, and only then sets published_at.
CREATE TABLE outbox_event (
    id             uuid         PRIMARY KEY, -- also the RabbitMQ message_id: consumers deduplicate on it
    aggregate_type varchar(50)  NOT NULL,    -- e.g. 'booking'
    aggregate_id   uuid         NOT NULL,
    event_type     varchar(100) NOT NULL,    -- e.g. 'booking.confirmed'; also the routing key
    payload        jsonb        NOT NULL,    -- ids and times only, never personal data
    traceparent    varchar(55),              -- W3C trace context of the request that wrote the event (M5)
    created_at     timestamptz  NOT NULL,
    published_at   timestamptz,              -- null = still to be published
    attempts       integer      NOT NULL DEFAULT 0, -- publish attempts, successful or not
    CONSTRAINT outbox_event_attempts_ck CHECK (attempts >= 0)
);

-- The relay only reads pending rows, oldest first. A partial index stays small however much
-- published history accumulates.
CREATE INDEX outbox_event_pending_idx ON outbox_event (created_at) WHERE published_at IS NULL;
