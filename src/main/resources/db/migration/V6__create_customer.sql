-- Profile of someone who books slots. id is also the user_account id (shared primary key), so the
-- e-mail stays in user_account only.
CREATE TABLE customer (
    id   uuid         PRIMARY KEY CONSTRAINT customer_user_fk REFERENCES user_account (id),
    name varchar(120) NOT NULL
);
