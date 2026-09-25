# N05 — Netsis senkronizasyon çekirdeği

Bu görev gerçek Netsis endpoint/auth biçimini uydurmaz. Gerçek adapter N06'da, yetkili Netsis sürümü ve test bilgileriyle doğrulanacaktır.

## Sınır

`CatalogGateway` yalnız ERP'den **okuma** sözleşmesidir. Uygulama ERP veritabanına doğrudan yazmaz.

Varsayılan `NETSIS_DRIVER=disabled` durumunda gateway `configured=false` döner ve sync çağrısı başarısız kaydedilir; sahte başarı üretmez.

## Sürüm ve idempotency

- Product ve SKU için ERP external id benzersizdir.
- Her snapshot monoton `sourceRevision` taşır.
- Daha düşük revision `STALE` olarak kaydedilir ve mevcut veriyi değiştirmez.
- Aynı revision + aynı checksum idempotent `UNCHANGED` olur.
- Aynı revision + farklı checksum source conflict sayılır ve sync fail eder.
- Daha yüksek revision ERP-owned alanları günceller.
- SEO slug, zengin açıklama, publication kararı, kategori merchandising'i, varyant option mapping'i ve sıralı görseller sync tarafından silinmez.

## Full / delta

FULL ve DELTA aynı projection writer yolunu kullanır. DELTA son başarılı watermark'ı gateway'e verir.

FULL uzlaştırması yalnız **tüm sayfalar başarıyla tamamlandıktan sonra** çalışır. Tamamlanmış full sync'te görülmeyen Product/SKU silinmez; yalnız ERP-active flag'i pasifleştirilir. Gateway sayfa ortasında hata verirse toplu pasifleştirme hiç çalışmaz.

## Eşzamanlılık

Aynı ERP Product/SKU için PostgreSQL transaction-scoped advisory lock alınır. Unique constraint + revision kontrolü ile paralel worker'lar duplicate üretmez ve eski veri yeniyi ezmez.

## Kalıcı işler

`durable_jobs` PostgreSQL tablosu worker state'ini saklar.

- READY → RUNNING claim: `FOR UPDATE SKIP LOCKED`
- claim sırasında attempt artırılır
- hata: exponential backoff ile READY veya max attempt sonrası DEAD
- process çökerse lock timeout sonrası stale RUNNING job yeniden READY yapılır
- aktif aynı business key için partial unique index duplicate job'ı engeller
- worker varsayılan kapalıdır (`CATALOG_SYNC_WORKER_ENABLED=false`) çünkü gerçek Netsis adapter N06'da doğrulanmadan otomatik ERP trafiği başlatılmaz

Bu worker altyapısı sonraki Elasticsearch, sipariş export ve bildirim outbox işlerine temel oluşturur.
