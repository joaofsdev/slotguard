-- Credentials and role of every user. Provider and customer profiles share this primary key,
-- so the e-mail lives in exactly one place.
CREATE TABLE user_account (
    id            uuid         PRIMARY KEY,
    email         varchar(320) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role          varchar(20)  NOT NULL,
    created_at    timestamptz  NOT NULL,
    CONSTRAINT user_account_role_ck CHECK (role IN ('PROVIDER', 'CUSTOMER'))
);

-- Unique per e-mail regardless of case; also serves the login lookup (WHERE lower(email) = ?).
CREATE UNIQUE INDEX user_account_email_uk ON user_account (lower(email));
