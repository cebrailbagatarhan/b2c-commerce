-- Lift/confidence ranking for "birlikte alınanlar". Aggregates only (no order or account ids).
--   confidence = orders(A and B) / orders(A)
--   lift       = orders(A and B) * N / (orders(A) * orders(B))
--   score      = confidence * lift
-- Existing rows keep score 0 until the next recompute, so they fall back to support ordering.
alter table catalog_copurchase_pairs
    add column confidence numeric(8,6) not null default 0 check (confidence >= 0 and confidence <= 1),
    add column lift numeric(14,6) not null default 0 check (lift >= 0),
    add column score numeric(18,6) not null default 0 check (score >= 0);
create index ix_copurchase_pairs_rank on catalog_copurchase_pairs(product_id, score desc, support_orders desc);
