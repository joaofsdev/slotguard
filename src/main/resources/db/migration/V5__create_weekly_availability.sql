-- Recurring weekly working windows, expressed in the provider's own time zone
-- (e.g. Monday 09:00-12:00 in America/Sao_Paulo). A window never crosses midnight.
CREATE TABLE weekly_availability (
    id          uuid     PRIMARY KEY,
    provider_id uuid     NOT NULL CONSTRAINT weekly_availability_provider_fk REFERENCES provider (id),
    day_of_week smallint NOT NULL, -- ISO-8601: 1 = Monday ... 7 = Sunday
    start_time  time     NOT NULL,
    end_time    time     NOT NULL,
    CONSTRAINT weekly_availability_dow_ck CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT weekly_availability_period_ck CHECK (end_time > start_time),
    -- Windows of the same provider on the same day must not overlap. There is no built-in range
    -- type for time, so both ends are placed on a fixed date and compared as tsrange; '[)' makes
    -- 09:00-12:00 and 12:00-13:00 adjacent, not overlapping. The domain checks this too, but the
    -- database is the guarantee.
    CONSTRAINT weekly_availability_no_overlap EXCLUDE USING gist (
        provider_id WITH =,
        day_of_week WITH =,
        tsrange(DATE '2000-01-01' + start_time, DATE '2000-01-01' + end_time, '[)') WITH &&
    )
);
-- No separate FK index: the GiST index behind the exclusion constraint starts with provider_id
-- and serves "load the availability of this provider".
