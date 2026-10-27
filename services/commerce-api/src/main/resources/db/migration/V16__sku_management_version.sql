-- Preserve SKU IDs, order references and all commercial values.
alter table catalog_skus
    add column source_kind varchar(16) not null default 'ERP'
        check (source_kind in ('ERP', 'ADMIN')),
    add column management_version bigint not null default 0
        check (management_version >= 0);

-- Only positively identified manual rows become editable. Unknown rows stay ERP-owned.
update catalog_skus s set source_kind = 'ADMIN'
from catalog_products p
where s.product_id = p.id and p.source_kind = 'ADMIN'
  and s.erp_sku_id like 'ADMIN-SKU-%';

-- All writers participate, including legacy product editing, stock consumption and sync.
create function bump_catalog_sku_management_version() returns trigger language plpgsql as $$
begin
    new.management_version := old.management_version + 1;
    return new;
end;
$$;
create trigger catalog_sku_management_version
before update on catalog_skus
for each row execute function bump_catalog_sku_management_version();
