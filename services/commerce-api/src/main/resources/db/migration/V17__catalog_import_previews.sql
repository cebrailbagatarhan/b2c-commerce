-- Reviewed imports are immutable and bound to the staff member who prepared them.
create table catalog_import_previews (
    id uuid primary key,
    staff_id bigint not null references staff_accounts(id),
    plan jsonb not null,
    status varchar(16) not null default 'PREVIEW' check (status in ('PREVIEW','APPLIED')),
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '30 minutes',
    applied_at timestamptz
);
create index ix_catalog_import_previews_expiry on catalog_import_previews(expires_at) where status='PREVIEW';
