-- Coupon uses are released exactly once when an unpaid order is cancelled or expires.
-- Existing redemptions stay active (released_at null); no data is rewritten.
alter table pricing_coupon_redemptions
    add column if not exists released_at timestamptz;
