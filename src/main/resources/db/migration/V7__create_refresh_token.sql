-- Opaque refresh tokens. Only a SHA-256 hash of the token is stored: a database leak does not
-- leak usable tokens. SHA-256 (not BCrypt) is enough because the token is 256 random bits, so
-- there is nothing to brute-force, and an unsalted hash can be looked up directly.
CREATE TABLE refresh_token (
    id         uuid        PRIMARY KEY,
    user_id    uuid        NOT NULL CONSTRAINT refresh_token_user_fk REFERENCES user_account (id),
    -- Every token issued by rotation from the same login shares a family. If an already-used token
    -- shows up again, someone copied it: the whole family is revoked.
    family_id  uuid        NOT NULL,
    token_hash varchar(64) NOT NULL, -- hex-encoded SHA-256
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz, -- null while the token can still be used
    created_at timestamptz NOT NULL,
    -- Unique, and its index serves the lookup on every POST /auth/refresh.
    CONSTRAINT refresh_token_hash_uk UNIQUE (token_hash),
    CONSTRAINT refresh_token_hash_length_ck CHECK (length(token_hash) = 64)
);

-- FK index.
CREATE INDEX refresh_token_user_idx ON refresh_token (user_id);
-- Serves "revoke every token of this family" when reuse is detected.
CREATE INDEX refresh_token_family_idx ON refresh_token (family_id);
