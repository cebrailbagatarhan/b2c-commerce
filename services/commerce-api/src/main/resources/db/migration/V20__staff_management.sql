-- Staff management: forced password change, display name and optimistic locking.
alter table staff_accounts
    add column display_name varchar(120),
    add column must_change_password boolean not null default false,
    add column version bigint not null default 0;

create index ix_staff_audit_events_action_time
    on staff_audit_events(action, created_at desc);
create index ix_staff_account_roles_role
    on staff_account_roles(role, staff_account_id);
