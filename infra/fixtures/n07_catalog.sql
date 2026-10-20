insert into catalog_brands(id, slug, name, erp_external_id, is_active)
values
  (7001, 'n07-test-brand', 'Örnek API Test Markası', 'ERP-N07-BRAND', true);

insert into catalog_categories(id, slug, name, sort_order, is_active)
values
  (7001, 'kirtasiye', 'Kırtasiye', 10, true),
  (7002, 'elektronik', 'Elektronik', 20, true);

insert into catalog_products(
  id, erp_product_id, slug, brand_id, name, description,
  is_active, publication_status, published_at, source_revision, external_version
)
values
  (7001, 'ERP-N07-P-1', 'daily-grid-defter', 7001, 'Daily Grid Spiralli Defter', 'PostgreSQL katalog projection üzerinden gelen N07 test ürünü.', true, 'PUBLISHED', now() - interval '10 minutes', 1, 'v1'),
  (7002, 'ERP-N07-P-2', 'compact-tr-klavye', 7001, 'Compact TR Klavye', 'Gerçek API zincirini doğrulayan ikinci N07 test ürünü.', true, 'PUBLISHED', now() - interval '9 minutes', 1, 'v1'),
  (7003, 'ERP-N07-P-3', 'gizli-n07-urun', 7001, 'Yayın Dışı N07 Ürün', 'Bu ürün HTML veya public JSON içinde görünmemelidir.', true, 'DRAFT', null, 1, 'v1');

insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
values
  (7001, 7001, 0, true),
  (7002, 7002, 0, true),
  (7003, 7001, 0, true);

insert into catalog_skus(
  id, product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
  currency, vat_rate, public_price, compare_at_price, stock_quantity,
  is_active, source_revision, external_version
)
values
  (7001, 7001, 'ERP-N07-SKU-1', 'N07-DEFTER', 'default', '8690000007101', 'AD', 'TRY', 20.00, 189.90, null, 12.000, true, 1, 'v1'),
  (7002, 7002, 'ERP-N07-SKU-2', 'N07-KLAVYE', 'default', '8690000007102', 'AD', 'TRY', 20.00, 1399.00, null, 5.000, true, 1, 'v1'),
  (7003, 7003, 'ERP-N07-SKU-3', 'N07-GIZLI', 'default', '8690000007103', 'AD', 'TRY', 20.00, 9999.00, null, 99.000, true, 1, 'v1');

-- N25: isolated browser evidence for collections and variant-aware comparison.
insert into catalog_products(id,erp_product_id,slug,brand_id,name,description,is_active,publication_status,published_at)
values (7004,'ERP-N25-P-4','n25-cizgili-defter',7001,'N25 Çizgili Defter','Karşılaştırma için yayınlanmış test ürünü.',true,'PUBLISHED',now()-interval '8 minutes');
insert into catalog_product_categories(product_id,category_id,is_primary) values (7004,7001,true);
insert into catalog_skus(id,product_id,erp_sku_id,sku_code,variant_key,public_price,stock_quantity,is_active)
values (7004,7004,'ERP-N25-SKU-4','N25-DEFTER','default',99.90,3,true),
       (7005,7001,'ERP-N25-SKU-5','N25-BUYUK-DEFTER','large',299.90,0,true);
insert into catalog_attributes(id,code,name,data_type) values (7001,'paper-size','Kağıt boyutu','TEXT');
insert into catalog_product_attribute_values(product_id,attribute_id,value_text) values (7001,7001,'A5'),(7004,7001,'A4');
insert into marketing_campaigns(name,slug,status,banner_text,target_scope,target_key,starts_at,ends_at)
values ('N25 Haftanın kırtasiye seçkisi','n25-haftanin-kirtasiye-seckisi','ACTIVE','Kırtasiye ürünlerini birlikte keşfet.','CATEGORY','kirtasiye',now()-interval '1 day',now()+interval '3 days'),
       ('N25 Yaklaşan elektronik','n25-yaklasan-elektronik','ACTIVE','Yakında başlıyor.','CATEGORY','elektronik',now()+interval '2 days',now()+interval '5 days'),
       ('N25 Gizli koleksiyon','n25-gizli-koleksiyon','DRAFT','Gösterilmemeli.','ALL',null,now()-interval '1 day',now()+interval '3 days');
