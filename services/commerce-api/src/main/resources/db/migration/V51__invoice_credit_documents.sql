-- N15 internal part: return / credit documents (iade faturası) and cancellation documents (iptal belgesi).
-- Additive: they reuse the invoice_documents job table (V35), so the existing state machine, lease,
-- outbox-style retry and private file storage apply unchanged. Existing SALE rows are not touched.
-- No real provider, GİB schema or credential is encoded here (DIS_BAGIMLILIK).
--
--   RETURN : created from exactly one SUCCEEDED payment_refunds row of kind RETURN. The lines and tax
--            are snapshotted at creation from the refund's own computed payment_refund_lines (never from
--            client input). At most one per refund (ux_invoice_documents_one_return_per_refund).
--   CANCEL : voids the whole sales invoice of a cancelled order. At most one per order.
--
-- A credit document always refers to the ISSUED sales document it corrects (original_document_id).
alter table invoice_documents drop constraint invoice_documents_kind_check;
alter table invoice_documents
    add constraint ck_invoice_documents_kind check (kind in ('SALE', 'RETURN', 'CANCEL'));

alter table invoice_documents
    -- Opaque public handle used by admin/customer endpoints (NULL for SALE, which is addressed by order key).
    add column document_key varchar(64),
    add column original_document_id bigint references invoice_documents(id) on delete cascade,
    add column refund_id bigint references payment_refunds(id),
    add column reason varchar(500),
    -- Immutable lines / tax / totals the provider payload is built from.
    add column snapshot jsonb;

alter table invoice_documents add constraint ck_invoice_documents_kind_links check (
    (kind = 'SALE' and original_document_id is null and refund_id is null and document_key is null and snapshot is null)
    or (kind = 'RETURN' and original_document_id is not null and refund_id is not null
        and document_key is not null and snapshot is not null)
    or (kind = 'CANCEL' and original_document_id is not null and refund_id is null
        and document_key is not null and snapshot is not null));

create unique index ux_invoice_documents_document_key on invoice_documents(document_key) where document_key is not null;
create unique index ux_invoice_documents_one_return_per_refund on invoice_documents(refund_id) where kind = 'RETURN';
create unique index ux_invoice_documents_one_cancel_per_order on invoice_documents(order_id) where kind = 'CANCEL';
create index ix_invoice_documents_original on invoice_documents(original_document_id) where original_document_id is not null;

-- Once created, what a document refers to and what it says never changes (status columns still do).
create function invoice_document_identity_immutable() returns trigger as $$
begin
    if new.kind is distinct from old.kind
        or new.order_id is distinct from old.order_id
        or new.idempotency_key is distinct from old.idempotency_key
        or new.refund_id is distinct from old.refund_id
        or new.original_document_id is distinct from old.original_document_id
        or new.document_key is distinct from old.document_key
        or new.snapshot is distinct from old.snapshot
        or new.reason is distinct from old.reason then
        raise exception 'invoice document identity and snapshot are immutable';
    end if;
    return new;
end;
$$ language plpgsql;

create trigger invoice_document_identity_immutable
    before update on invoice_documents
    for each row execute function invoice_document_identity_immutable();
