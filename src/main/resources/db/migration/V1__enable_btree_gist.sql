-- btree_gist lets a GiST index combine plain equality (provider_id WITH =) with range overlap (&&).
-- Exclusion constraints in V5 (availability) and later in booking depend on it.
-- It ships in the contrib package of the official postgres image and is available on Neon.
CREATE EXTENSION IF NOT EXISTS btree_gist;
