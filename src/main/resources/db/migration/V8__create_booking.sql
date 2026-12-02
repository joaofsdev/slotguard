-- A customer's reservation of a provider's time. Times are timestamptz, always written in UTC.
CREATE TABLE booking (
    id          uuid        PRIMARY KEY,
    provider_id uuid        NOT NULL CONSTRAINT booking_provider_fk REFERENCES provider (id),
    offering_id uuid        NOT NULL CONSTRAINT booking_offering_fk REFERENCES offering (id),
    customer_id uuid        NOT NULL CONSTRAINT booking_customer_fk REFERENCES customer (id),
    start_at    timestamptz NOT NULL,
    end_at      timestamptz NOT NULL,
    status      varchar(20) NOT NULL,
    created_at  timestamptz NOT NULL,
    version     bigint      NOT NULL, -- optimistic locking: a stale cancel fails instead of overwriting
    CONSTRAINT booking_status_ck CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    CONSTRAINT booking_period_ck CHECK (end_at > start_at),
    -- THE guarantee against double booking. For the same provider, no two CONFIRMED bookings may
    -- have overlapping [start_at, end_at) ranges: not only equal starts, any overlap
    -- (10:00-11:00 vs 10:30-11:30). '[)' makes back-to-back bookings (10:00-11:00, 11:00-12:00)
    -- legal. Cancelled bookings are excluded by the WHERE clause, so cancelling frees the slot.
    -- Concurrent inserts are serialized by the index: the second one waits for the first to commit,
    -- then fails with SQLState 23P01 (exclusion_violation).
    CONSTRAINT booking_no_overlap EXCLUDE USING gist (
        provider_id WITH =,
        tstzrange(start_at, end_at, '[)') WITH &&
    ) WHERE (status = 'CONFIRMED')
);

-- GET /providers/me/bookings?from&to (includes cancelled ones, so the partial GiST index above
-- cannot serve it) and the busy-time lookup for slots. Also covers the provider FK.
CREATE INDEX booking_provider_start_idx ON booking (provider_id, start_at);
-- GET /customers/me/bookings, newest first. Also covers the customer FK.
CREATE INDEX booking_customer_start_idx ON booking (customer_id, start_at DESC);
-- FK index.
CREATE INDEX booking_offering_idx ON booking (offering_id);
