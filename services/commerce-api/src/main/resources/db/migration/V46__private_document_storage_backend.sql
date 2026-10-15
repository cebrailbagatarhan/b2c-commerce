-- Private document storage port (7. tur): every stored private document now records where its bytes live.
--   storage_backend = 'database'  bytes are in the row's bytea column (all rows written before this migration)
--   storage_backend = 's3'        bytes are in the private S3-compatible bucket under storage_key, column is NULL
-- Existing rows keep working unchanged; the keys are deterministic (kind + numeric id) so they can be derived.
-- The backfill job (private-documents.backfill.*, default off) moves 'database' rows to 's3' after verifying
-- size and SHA-256, then sets the bytea column to NULL.

-- invoice documents -----------------------------------------------------------------------------
alter table invoice_document_files alter column content drop not null;
alter table invoice_document_files
    add column storage_backend varchar(16) not null default 'database'
        check (storage_backend in ('database', 's3')),
    add column storage_key varchar(120);
update invoice_document_files set storage_key = 'invoice/' || document_id || '/' || format where storage_key is null;
alter table invoice_document_files
    add constraint ck_invoice_document_files_storage check (
        storage_key is not null and (storage_backend <> 's3' or content is null));
create index ix_invoice_document_files_inline on invoice_document_files(id)
    where storage_backend = 'database' and content is not null;

-- carrier shipping labels (label columns stay NULL when there is no label) ------------------------
alter table carrier_shipments
    add column label_storage_backend varchar(16)
        check (label_storage_backend is null or label_storage_backend in ('database', 's3')),
    add column label_storage_key varchar(120);
update carrier_shipments
set label_storage_backend = 'database', label_storage_key = 'carrier-label/' || id
where label_content is not null;
alter table carrier_shipments
    add constraint ck_carrier_label_storage check (
        (label_storage_backend is null and label_storage_key is null)
        or (label_storage_backend is not null and label_storage_key is not null
            and (label_storage_backend <> 's3' or label_content is null)));
-- V36 required "label_format is null exactly when label_content is null"; an s3 label has a format but no column bytes.
alter table carrier_shipments drop constraint ck_carrier_label_pair;
alter table carrier_shipments
    add constraint ck_carrier_label_pair check (
        (label_format is null) = (label_content is null and label_storage_backend is distinct from 's3'));
create index ix_carrier_shipments_label_inline on carrier_shipments(id)
    where label_storage_backend = 'database' and label_content is not null;

-- catalog export files ----------------------------------------------------------------------------
alter table catalog_export_files alter column content drop not null;
alter table catalog_export_files
    add column storage_backend varchar(16) not null default 'database'
        check (storage_backend in ('database', 's3')),
    add column storage_key varchar(120);
update catalog_export_files set storage_key = 'catalog-export/' || job_id where storage_key is null;
alter table catalog_export_files
    add constraint ck_catalog_export_files_storage check (
        storage_key is not null and (storage_backend <> 's3' or content is null));
create index ix_catalog_export_files_inline on catalog_export_files(job_id)
    where storage_backend = 'database' and content is not null;
