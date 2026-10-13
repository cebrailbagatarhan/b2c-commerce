-- Additive: profile fields, optimistic version, soft-erasure state and coarse session labels.
-- No existing row is rewritten; orders, invoices and their snapshots are not touched.
alter table customer_accounts
    add column if not exists full_name varchar(180),
    add column if not exists phone varchar(40),
    add column if not exists version integer not null default 0 check (version >= 0),
    add column if not exists deleted_at timestamptz;

alter table customer_accounts drop constraint if exists customer_accounts_status_check;
alter table customer_accounts
    add constraint customer_accounts_status_check
    check (status in ('ACTIVE', 'DISABLED', 'DELETED'));

-- Coarse "Browser · OS" label only. The IP address is intentionally never stored.
alter table customer_sessions
    add column if not exists user_agent_summary varchar(80);

alter table customer_access_events drop constraint if exists customer_access_events_event_type_check;
alter table customer_access_events
    add constraint customer_access_events_event_type_check
    check (event_type in (
        'REGISTERED',
        'EMAIL_VERIFIED',
        'LOGIN_SUCCEEDED',
        'LOGIN_FAILED',
        'PASSWORD_RESET_REQUESTED',
        'PASSWORD_RESET_COMPLETED',
        'PASSWORD_CHANGED',
        'PROFILE_UPDATED',
        'SESSION_REVOKED',
        'OTHER_SESSIONS_REVOKED',
        'DATA_EXPORTED',
        'ACCOUNT_DELETED'
    ));
