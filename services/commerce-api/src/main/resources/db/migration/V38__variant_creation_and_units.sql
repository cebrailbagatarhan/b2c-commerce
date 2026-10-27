-- N24 K1: explicit sale unit and package quantity per SKU, and a barcode guard.
--
-- `catalog_skus.unit` stays untouched: it is the free-text unit the ERP sent and is
-- never reinterpreted. `sale_unit` is the closed set the storefront and admin reason about.
-- `package_quantity` is how many base items one sold unit contains (KUTU = 12 ADET means
-- sale_unit KUTU, package_quantity 12). For non-package units it is always exactly 1.
alter table catalog_skus
    add column sale_unit varchar(16) not null default 'ADET'
        check (sale_unit in ('ADET', 'KUTU', 'PAKET', 'KOLI', 'GRAM', 'KG', 'LITRE', 'METRE')),
    add column package_quantity numeric(14,3) not null default 1
        check (package_quantity > 0),
    add constraint ck_catalog_skus_package_quantity
        check (sale_unit in ('KUTU', 'PAKET', 'KOLI') or package_quantity = 1);

-- Best-effort mapping of recognised ERP unit text. Unknown text stays ADET; the original
-- `unit` value is kept so nothing is lost. Package units from the ERP keep quantity 1
-- because the ERP gives no conversion factor and none is guessed.
-- The management-version trigger is paused so a classification backfill does not look
-- like a commercial edit to concurrent admin forms.
alter table catalog_skus disable trigger catalog_sku_management_version;
update catalog_skus set sale_unit = case upper(btrim(unit))
    when 'KT' then 'KUTU' when 'KUTU' then 'KUTU' when 'BOX' then 'KUTU'
    when 'PK' then 'PAKET' when 'PKT' then 'PAKET' when 'PAKET' then 'PAKET'
    when 'KOLI' then 'KOLI'
    when 'GR' then 'GRAM' when 'GRAM' then 'GRAM'
    when 'KG' then 'KG' when 'KILO' then 'KG'
    when 'LT' then 'LITRE' when 'LITRE' then 'LITRE'
    when 'MT' then 'METRE' when 'M' then 'METRE' when 'METRE' then 'METRE'
    else 'ADET' end
where upper(btrim(unit)) in ('KT', 'KUTU', 'BOX', 'PK', 'PKT', 'PAKET', 'KOLI', 'GR', 'GRAM',
                             'KG', 'KILO', 'LT', 'LITRE', 'MT', 'M', 'METRE');
alter table catalog_skus enable trigger catalog_sku_management_version;

-- The same barcode must never silently stand for two different package contents.
-- Only manual (ADMIN) writes are guarded so an ERP sync is never blocked by a historical
-- clash; an admin write is still compared with every other row, including ERP rows.
-- A transaction-scoped advisory lock serialises two writers of the same barcode.
create function enforce_catalog_sku_barcode_package() returns trigger language plpgsql as $$
begin
    if new.source_kind <> 'ADMIN' or new.barcode is null or btrim(new.barcode) = '' then
        return new;
    end if;
    if tg_op = 'UPDATE'
        and new.barcode is not distinct from old.barcode
        and new.sale_unit = old.sale_unit
        and new.package_quantity = old.package_quantity then
        return new;
    end if;
    perform pg_advisory_xact_lock(hashtextextended('catalog_sku_barcode:' || new.barcode, 0));
    if exists (
        select 1 from catalog_skus o
        where o.barcode = new.barcode and o.id <> new.id
          and (o.sale_unit <> new.sale_unit or o.package_quantity <> new.package_quantity)
    ) then
        raise exception 'barcode maps to a different package quantity'
            using errcode = '23505', constraint = 'ck_catalog_sku_barcode_package';
    end if;
    return new;
end;
$$;
create trigger catalog_sku_barcode_package
before insert or update on catalog_skus
for each row execute function enforce_catalog_sku_barcode_package();
