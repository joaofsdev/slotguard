-- Offering durations must be whole multiples of the 15-minute booking grid (see Offering.DURATION_STEP_MINUTES).
-- The domain already rejects other values with a 422; this CHECK keeps the rule true for any writer.
-- Safe as a plain ADD CONSTRAINT because no environment holds data yet. On a table with existing rows,
-- the safe path would be ADD CONSTRAINT ... NOT VALID, fix the old rows, then VALIDATE CONSTRAINT.
ALTER TABLE offering
    ADD CONSTRAINT offering_duration_step_ck CHECK (duration_minutes % 15 = 0);
