-- A service a provider sells. Deleting is a soft delete (archived_at) because bookings keep
-- referencing the offering they were made for.
CREATE TABLE offering (
    id               uuid          PRIMARY KEY,
    provider_id      uuid          NOT NULL CONSTRAINT offering_provider_fk REFERENCES provider (id),
    name             varchar(120)  NOT NULL,
    duration_minutes integer       NOT NULL,
    price            numeric(12,2) NOT NULL,
    archived_at      timestamptz, -- null means active
    created_at       timestamptz   NOT NULL,
    CONSTRAINT offering_duration_ck CHECK (duration_minutes > 0 AND duration_minutes <= 720),
    CONSTRAINT offering_price_ck CHECK (price >= 0)
);

-- FK index; serves "list the offerings of this provider".
CREATE INDEX offering_provider_idx ON offering (provider_id);
