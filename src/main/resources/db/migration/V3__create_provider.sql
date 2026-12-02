-- Public profile of a professional. id is also the user_account id (shared primary key).
CREATE TABLE provider (
    id        uuid         PRIMARY KEY CONSTRAINT provider_user_fk REFERENCES user_account (id),
    name      varchar(120) NOT NULL,
    time_zone varchar(64)  NOT NULL, -- java.time.ZoneId, validated in the domain
    slug      varchar(80)  NOT NULL,
    -- Unique public URL; the backing index serves GET /providers/{slug}/slots.
    CONSTRAINT provider_slug_uk UNIQUE (slug)
);
