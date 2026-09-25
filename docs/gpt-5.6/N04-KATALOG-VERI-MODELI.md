# N04 — katalog ve görsel veri modeli

Yeni Java/PostgreSQL modeli, legacy PHP modelini **iş kuralı referansı** olarak inceler; tablo yapısını birebir kopyalamaz.

Korunan kurallar:
- ERP ürün/SKU kimliği benzersiz ve senkronizasyonun sabit anahtarıdır.
- ERP aktivitesi ile B2C yayın kararı ayrıdır.
- slug, açıklama, kategori düzeni, varyant sunumu ve sıralı görseller B2C merchandising verisidir; ERP sync bunları silmez.
- B2B fiyat alanları yeni public katalog modeline taşınmaz.
- TRY public fiyatı SKU düzeyinde tutulur; merkezi fiyatlama/KDV semantiği N10 ve gerçek Netsis doğrulaması N06 kapsamındadır.
- Object storage içinde yalnız storage key tutulur; public erişim URL'si yalnız HTTPS CDN politikasıyla üretilir.

S3 uyumlu adapter varsayılan olarak kapalıdır. Açmak için `CATALOG_MEDIA_ENABLED=true` ve endpoint/region/bucket/access key/secret/CDN base URL secret'ları çalışma ortamında sağlanır; repository içine secret yazılmaz.
