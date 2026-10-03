-- SQL fallback typo matching; no catalog data is rewritten.
create extension if not exists pg_trgm with schema public;
