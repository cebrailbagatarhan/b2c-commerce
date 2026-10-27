-- A mail whose provider call may have happened but whose SENT mark was lost must never be re-sent
-- automatically. The worker commits delivery_attempted_at before calling the provider; stale
-- recovery turns such rows into UNKNOWN_DELIVERY for a manual decision.
alter table notification_outbox
    add column delivery_attempted_at timestamptz;

alter table notification_outbox
    drop constraint notification_outbox_status_check;
alter table notification_outbox
    add constraint notification_outbox_status_check
    check (status in ('PENDING','PROCESSING','SENT','RETRY','DEAD','UNKNOWN_DELIVERY'));

create index ix_notification_outbox_unknown
    on notification_outbox(created_at) where status = 'UNKNOWN_DELIVERY';
