# Ortam değişkenleri ve canlı açılış kontrol listesi

Bu belge `services/commerce-api/src/main/resources/application.yml` içindeki her `${ENV:varsayılan}` değerini ve mağaza/panel (Next.js) değişkenlerini listeler. Gerçek değerler repoya, loglara veya metrik etiketlerine yazılmaz; `services/commerce-api/.env.example` yalnız güvenli yer tutucular içerir. "Secret" sütunu evet ise değer yalnız sağlayıcının secret deposunda tutulur.

Üretimde bir değişken "zorunlu" ise varsayılan değer güvenli veya yeterli **değildir**. Varsayılanın çalışan ortamda ne olduğunu ayarları okuyarak doğrula; bu belge çalışan ortamın kanıtı değildir.

## commerce-api (Java / Spring Boot)

### Mağaza markası

Gerçek marka adı henüz kararlaştırılmadı (kullanıcı kararı, 20 Ekim 2026); varsayılan **Örnek Mağaza**. Ad e-postalarda, deneme fatura belgelerinde, etiketlerde, satış kanalı akışında, TOTP yayıncı adında ve ürün değerlendirme/soru yanıtlarının yazarında kullanılır. Arayüz karşılığı için "Mağaza ve panel (Next.js)" bölümüne bak. Adı değiştirince API'yi yeniden başlat; storefront/admin için aşağıdaki öncelik ve derleme notunu uygula.

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `STORE_BRAND_NAME` | `Örnek Mağaza` | hayır (gerçek ad belli olunca **evet**) | Spring `store.brand-name`. `FEED_STORE_NAME` ve `STAFF_2FA_ISSUER` boşsa onların varsayılanı da budur | hayır |

### Çalışma, veritabanı, Redis

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `API_PORT` / `PORT` | `8081` | Platform verir | HTTP portu (`API_PORT` önceliklidir) | hayır |
| `SPRING_PROFILES_ACTIVE` | boş | Önerilir: `production` | `production` profili JSON (ECS) log biçimini açar | hayır |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | boş (yerelde düz metin) | hayır | `ecs`, `logstash` veya `gelf`; profilden bağımsız açar/değiştirir | hayır |
| `DB_URL` | `jdbc:postgresql://localhost:5432/commerce` | **evet** | PostgreSQL JDBC URL (TLS/özel ağ sağlayıcıya göre) | hayır |
| `DB_USERNAME` | `commerce` | **evet** | Veritabanı kullanıcısı | evet |
| `DB_PASSWORD` | `commerce` | **evet** | Veritabanı parolası; yerel varsayılan üretime taşınmaz | evet |
| `REDIS_HOST` | `127.0.0.1` | `CATALOG_CACHE_ENABLED=true` ise | Redis ana makinesi | hayır |
| `REDIS_PORT` | `6379` | cache açıksa | Redis portu | hayır |
| `REDIS_PASSWORD` | boş | cache açıksa | Redis parolası | evet |
| `COMMERCE_TRUSTED_PROXIES` | loopback + özel ağ CIDR listesi | Önerilir | `X-Forwarded-For` yalnız bu eşlerden kabul edilir; sağlayıcının proxy aralığını doğrula | hayır |

### Gözlemlenebilirlik (N21)

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `COMMERCE_MAX_BODY_BYTES` | `2097152` | Hayır | Çok parçalı olmayan istek gövdesinin üst sınırı (bayt); aşılırsa 413. Kimliksiz webhook ve giriş uçlarını korur; panel dosya yüklemeleri muaftır | hayır |
| `METRICS_TOKEN` | boş | Metrik toplanacaksa (en az 16 karakter) | `GET /actuator/prometheus` için `Authorization: Bearer <token>`. Boşsa uç nokta 404 verir | evet |
| `SYSTEM_HEALTH_DEAD_WARNING` | `1` | hayır | DEAD kayıt sayısı bu değerde "uyarı" | hayır |
| `SYSTEM_HEALTH_DEAD_CRITICAL` | `10` | hayır | DEAD kayıt sayısı bu değerde "kritik" | hayır |
| `SYSTEM_HEALTH_PAYMENT_DEAD_CRITICAL` | `1` | hayır | DEAD ödeme uzlaştırma işi bu değerde "kritik" | hayır |
| `SYSTEM_HEALTH_BACKLOG_WARNING` | `100` | hayır | Bekleyen kayıt sayısı uyarı eşiği | hayır |
| `SYSTEM_HEALTH_BACKLOG_CRITICAL` | `1000` | hayır | Bekleyen kayıt sayısı kritik eşiği | hayır |
| `SYSTEM_HEALTH_AGE_WARNING_SECONDS` | `300` | hayır | En eski bekleyen kaydın yaşı uyarı eşiği (sn) | hayır |
| `SYSTEM_HEALTH_AGE_CRITICAL_SECONDS` | `1800` | hayır | En eski bekleyen kaydın yaşı kritik eşiği (sn) | hayır |
| `SYSTEM_HEALTH_RESERVATION_GRACE_SECONDS` | `120` | hayır | Süresi dolan rezervasyon için tolerans (sn) | hayır |
| `SYSTEM_HEALTH_SYNC_STALE_WARNING_HOURS` | `6` | hayır | Son başarılı katalog senkronizasyonu yaşı uyarı (saat; yalnız işçi açıkken) | hayır |
| `SYSTEM_HEALTH_SYNC_STALE_CRITICAL_HOURS` | `24` | hayır | Aynısı kritik | hayır |
| `SYSTEM_HEALTH_SYNC_FAILED_WARNING` | `1` | hayır | Son 24 saatte başarısız senkron sayısı uyarı | hayır |
| `SYSTEM_HEALTH_SYNC_FAILED_CRITICAL` | `5` | hayır | Aynısı kritik | hayır |
| `SYSTEM_HEALTH_CACHE_SECONDS` | `15` | hayır | Metrik/gauge okumaları için rapor önbellek süresi | hayır |
| `CATALOG_ANOMALY_ENABLED` | `true` | hayır | Stok/fiyat anomali kaydı (`/veri-uyarilari`). `false` kayıt yazmayı durdurur, senkronizasyonu etkilemez | hayır |
| `CATALOG_ANOMALY_STOCK_DROP_PERCENT` | `70` | hayır | Stok düşüşü anomalisi: yüzde eşiği (`STOCK_DROP`, yüzde VE birim eşiği birlikte aşılmalı; sıfıra düşüş KRİTİK) | hayır |
| `CATALOG_ANOMALY_STOCK_DROP_MIN_UNITS` | `20` | hayır | Stok düşüşü anomalisi: en az düşen adet | hayır |
| `CATALOG_ANOMALY_STOCK_JUMP_PERCENT` | `300` | hayır | Stok sıçraması (`STOCK_JUMP`): yüzde eşiği (önceki stok 0 ise yalnız birim eşiği) | hayır |
| `CATALOG_ANOMALY_STOCK_JUMP_MIN_UNITS` | `100` | hayır | Stok sıçraması: en az artan adet | hayır |
| `CATALOG_ANOMALY_PRICE_CHANGE_PERCENT` | `30` | hayır | Fiyat değişimi (`PRICE_INCREASE`/`PRICE_DROP`) uyarı eşiği (yüzde, her iki yön) | hayır |
| `CATALOG_ANOMALY_PRICE_CRITICAL_PERCENT` | `70` | hayır | Fiyat değişimi KRİTİK eşiği (yüzde). Fiyatın 0'a/boşa çekilmesi her zaman KRİTİK | hayır |

**Metrik uç noktası tasarımı.** Barındırma platformları genelde yalnız servis portunu yönlendirir ve sağlık kontrolü ana porta gider; ayrı yönetim portu (`management.server.port`) sağlık uç noktalarını da taşıyacağından platform kontrolünü bozardı. Bu yüzden `/actuator/prometheus` ana portta kalır ama `MetricsAccessFilter` ile **Bearer token olmadan kapalıdır** (token yoksa 404, yanlışsa 401). Mağaza ve panel BFF'leri yalnız `/api/**` yolunu proxy'ler, tarayıcı bu uca erişemez. Toplayıcıyı (Prometheus/Grafana Agent) mümkünse özel ağdan çalıştır ve token'ı secret olarak ver. `/actuator/health` (liveness/readiness) açık kalır. Metrik etiketleri sabit kümedir (`check`, `metric`); kimlik, e-posta veya içerik etiket olmaz.

### Saha web vitals (N20)

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `WEB_VITALS_ENABLED` | `true` | hayır | `false` iken `POST /api/v1/telemetry/web-vitals` 204 döner ve hiçbir şey saklamaz | hayır |
| `WEB_VITALS_MAX_REQUESTS_PER_MINUTE_PER_CLIENT` | `30` | hayır | İstemci adresi başına dakikada istek sınırı (API örneği başına, bellekte) | hayır |
| `WEB_VITALS_MAX_REQUESTS_PER_MINUTE_GLOBAL` | `3000` | hayır | Tüm istemciler için dakikada toplam sınır (API örneği başına); veritabanını taşkından korur | hayır |
| `WEB_VITALS_RETENTION_ENABLED` | `true` | hayır | Eski saatlik sayaçları silen işçi | hayır |
| `WEB_VITALS_RETENTION_DAYS` | `30` | hayır | Saatlik sayaçların saklanma süresi (gün); panel en çok 7 günü okur | hayır |

**Ne toplanır, ne toplanmaz.** Mağaza tarayıcısı `web-vitals` paketiyle LCP, INP, CLS, TTFB ve FCP ölçer; `navigator.sendBeacon` ile mağazanın `/api/telemetry/web-vitals` BFF yoluna, oradan API'ye gönderir. Gönderilen alanlar yalnız metrik adı, değer, Google derecesi, **rota şablonu** (`/urun/[slug]`; gerçek URL, sorgu dizesi veya ürün adresi asla), cihaz sınıfı (görünüm genişliği 768 px altı = mobil) ve gezinme türüdür. BFF çerez, Authorization ve User-Agent başlıklarını API'ye iletmez; istemci adresi yalnız hız sınırı için bellekte tutulur, saklanmaz ve loglanmaz. Veritabanında ham olay yoktur: `web_vitals_hourly` tablosu saat × rota × metrik × cihaz × histogram kovası başına sayaç tutar (V40). p75 bu sayaçlardan hesaplanır; kova kenarları Google eşiklerini içerir, bu yüzden derece kesin, p75 değeri kova içinde doğrusal yaklaşıktır. Gezinme türü doğrulanır ama saklanmaz.

**Rıza.** Mağazada şu an çerez/analitik rıza mekanizması yoktur; bu özellik kimlik, çerez veya kalıcı tanımlayıcı üretmediği için rıza olmadan çalışır. Tarayıcının Do Not Track ve Global Privacy Control sinyallerine uyulur (ölçüm yapılmaz). Hukuki değerlendirme (KVKK aydınlatma metni, gerekirse rıza şartı) işletmeye aittir; rıza zorunlu görülürse `STOREFRONT_VITALS_SAMPLE_RATE=0` ile kapatılır ve rıza mekanizması eklenince açılır. Aydınlatma metninde bu ölçüm belirtilmelidir.

**Bilinen sınırlar.** LCP, FCP ve TTFB açılış sayfasının rotasına, INP ve CLS sayfa ömrü sonundaki rotaya yazılır (çok sayfalı oturumlarda yaklaşıktır). Hız sınırı API örneği başınadır; birden çok örnekte etkin sınır örnek sayısıyla çarpılır. Ölçüm alanı verisidir: gerçek trafik olmadan değer birikmez, laboratuvar ölçümü (`npm run measure:vitals`) yerine geçmez.

### Özel belge depolama (fatura, kargo etiketi, katalog dışa aktarma dosyası)

Bu belgeler kişisel veri taşır; **herkese açık medya kovasına/CDN'e konmaz**. İndirme her zaman API'den akıtılarak, mevcut yetki ve denetimle yapılır; imzalı veya uzun ömürlü URL verilmez. Her satır kendi `storage_backend` + `storage_key` değerini taşır (V46): eski satırlar `database`'te okunmaya devam eder, yeni satırlar yapılandırılan arka uca yazılır.

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `PRIVATE_DOCUMENTS_BACKEND` | `database` | hayır | Yeni belgelerin yazılacağı yer: `database` veya `s3` | hayır |
| `PRIVATE_DOCUMENTS_S3_ENABLED` | `false` | `s3` kullanılırsa `true` | S3 deposunu kurar (arka uç `database` iken de eski/aktarılan satırları okumak için açık kalmalı) | hayır |
| `PRIVATE_DOCUMENTS_S3_ENDPOINT` | boş | S3 uyumlu (MinIO vb.) için | Uç nokta; AWS S3'te boş | hayır |
| `PRIVATE_DOCUMENTS_S3_REGION` | `us-east-1` | hayır | Bölge | hayır |
| `PRIVATE_DOCUMENTS_S3_BUCKET` | boş | S3 açıksa | **Özel** kova; medya kovasından ayrı olmalı, herkese açık erişim kapalı | hayır |
| `PRIVATE_DOCUMENTS_S3_PREFIX` | `private/` | hayır | Nesne anahtarı öneki | hayır |
| `PRIVATE_DOCUMENTS_S3_ACCESS_KEY` | boş | S3 açıksa | Yalnız bu kovaya yazma/okuma/silme yetkili anahtar (medya anahtarından ayrı) | evet |
| `PRIVATE_DOCUMENTS_S3_SECRET_KEY` | boş | S3 açıksa | Gizli anahtar | evet |
| `PRIVATE_DOCUMENTS_S3_PATH_STYLE` | `true` | hayır | Path-style adresleme (MinIO için gerekli) | hayır |
| `PRIVATE_DOCUMENTS_S3_SSE` | `AES256` | hayır | Sunucu tarafı şifreleme başlığı: `AES256`, `aws:kms` veya `none` (`none` yalnız şifreleme yapılandırılmamış yerel MinIO için) | hayır |
| `PRIVATE_DOCUMENTS_S3_KMS_KEY_ID` | boş | `aws:kms` ise isteğe bağlı | KMS anahtar kimliği | hayır |
| `PRIVATE_DOCUMENTS_BACKFILL_ENABLED` | `false` | hayır | Açılışta bir kez, `database`'teki belgeleri S3'e kopyalar | hayır |
| `PRIVATE_DOCUMENTS_BACKFILL_DRY_RUN` | `true` | hayır | `true` iken yalnız aday sayısını raporlar, hiçbir şey yazmaz | hayır |
| `PRIVATE_DOCUMENTS_BACKFILL_BATCH_SIZE` | `100` | hayır | Tur başına satır (en çok 1000) | hayır |
| `PRIVATE_DOCUMENTS_BACKFILL_MAX_ROWS` | `0` | hayır | Koşu başına üst sınır (0 = sınırsız) | hayır |
| `PRIVATE_DOCUMENTS_SWEEPER_ENABLED` | `false` | hayır | Satırı kalmamış (sahipsiz) kova nesnelerini tarayan periyodik iş; `S3_ENABLED=true` gerektirir | hayır |
| `PRIVATE_DOCUMENTS_SWEEPER_DRY_RUN` | `true` | hayır | `true` iken yalnız sayar, silmez | hayır |
| `PRIVATE_DOCUMENTS_SWEEPER_GRACE_HOURS` | `24` | hayır | Bu süreden genç nesneler asla silinmez | hayır |
| `PRIVATE_DOCUMENTS_SWEEPER_PAGE_SIZE` / `_MAX_DELETES` | `500` / `1000` | hayır | Liste sayfası ve koşu başına silme üst sınırı | hayır |
| `PRIVATE_DOCUMENTS_SWEEPER_INTERVAL_MS` / `_INITIAL_DELAY_MS` | `21600000` / `600000` | hayır | Tur aralığı ve ilk gecikme | hayır |

Sahipsiz nesne taraması: kovadaki `invoice/`, `carrier-label/`, `catalog-export/` anahtarlarını sayfa sayfa listeler; üç tablodan hiçbiri anahtara başvurmuyorsa **ve** nesne grace süresinden eskiyse siler. Tanınmayan anahtarlar listelenmez, dolayısıyla silinmez. `database` arka uçlu bir satırın anahtarı da başvuru sayılır (backfill yarıda kaldıysa nesne korunur). Denetim kaydı (`PRIVATE_DOCUMENT_ORPHAN_SWEEP`) yalnız sayıları taşır. Önce dry-run ile sayıyı kontrol et, sonra `SWEEPER_DRY_RUN=false`.

Aktarım işi (backfill) idempotenttir ve kaldığı yerden sürer: yalnız `storage_backend='database'` satırlar taranır; nesne yazıldıktan sonra geri okunur, boyut + SHA-256 uyuşursa aynı komutla satır `s3` olur ve `bytea` sütunu NULL'lanır, uyuşmazsa satır dokunulmadan kalır ve hatalı sayılır. Her koşu `PRIVATE_DOCUMENT_BACKFILL` olarak denetim kaydına yazılır. Önerilen sıra: `S3_ENABLED=true` → `BACKFILL_ENABLED=true` (dry-run) → sayıyı kontrol et → `BACKFILL_DRY_RUN=false` → bitince `BACKFILL_ENABLED=false`.

**Yerel deneme (MinIO).** `HARF_LOCAL_MINIO_PASSWORD` (en az 16 karakter) verip `docker compose -f compose.local.yml --profile storage up` ile MinIO ve `harf-private` kovası (herkese açık erişimsiz, sürümlemeli) açılır; API için `PRIVATE_DOCUMENTS_S3_ENABLED=true PRIVATE_DOCUMENTS_BACKEND=s3` verilir. Yerel MinIO'da KMS kurulu olmadığından compose `PRIVATE_DOCUMENTS_S3_SSE=none` kullanır. MinIO imaj etiketleri sabittir ancak bu depoda Docker olmadığı için compose dosyası çalıştırılarak doğrulanmadı.

### Katalog, medya, arama

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `NETSIS_DRIVER` | `disabled` | Netsis bağlanana kadar `disabled` | Netsis sürücüsü; gerçek bilgi olmadan açılmaz | hayır |
| `CATALOG_CACHE_ENABLED` | `false` | önerilir | Redis ile herkese açık katalog önbelleği | hayır |
| `CATALOG_CACHE_TTL_SECONDS` | `300` | hayır | Önbellek süresi | hayır |
| `CATALOG_MEDIA_ENABLED` | `false` | **evet** (görsel yükleme için `true`) | S3/CDN görsel depolama | hayır |
| `CATALOG_MEDIA_ENDPOINT` | boş | medya açıksa | S3 uyumlu uç nokta | hayır |
| `CATALOG_MEDIA_REGION` | `us-east-1` | medya açıksa | S3 bölgesi | hayır |
| `CATALOG_MEDIA_BUCKET` | boş | medya açıksa | Kova adı | hayır |
| `CATALOG_MEDIA_ACCESS_KEY` | boş | medya açıksa | S3 erişim anahtarı | evet |
| `CATALOG_MEDIA_SECRET_KEY` | boş | medya açıksa | S3 gizli anahtarı | evet |
| `CATALOG_MEDIA_CDN_BASE_URL` | boş | medya açıksa | Herkese açık CDN kök adresi | hayır |
| `CATALOG_MEDIA_MAX_BYTES` | `10485760` | hayır | Tek görsel üst sınırı (bayt) | hayır |
| `CATALOG_MEDIA_UPLOAD_MAX_FILE_SIZE` | `25MB` | hayır | Multipart dosya sınırı | hayır |
| `CATALOG_MEDIA_UPLOAD_MAX_REQUEST_SIZE` | `26MB` | hayır | Multipart istek sınırı | hayır |
| `CATALOG_SYNC_WORKER_ENABLED` | `false` | Netsis bağlıysa **evet** | Katalog senkronizasyon işçisi | hayır |
| `CATALOG_SYNC_POLL_DELAY_MS` | `5000` | hayır | İşçi yoklama aralığı | hayır |
| `CATALOG_SYNC_LOCK_TIMEOUT_SECONDS` | `120` | hayır | Takılan iş kilidi süresi | hayır |
| `CATALOG_SYNC_BASE_BACKOFF_SECONDS` | `5` | hayır | Yeniden deneme taban beklemesi | hayır |
| `CATALOG_SYNC_MAX_BACKOFF_SECONDS` | `300` | hayır | Yeniden deneme üst beklemesi | hayır |
| `SEARCH_ELASTICSEARCH_ENABLED` | `false` | arama motoru kullanılacaksa | Elasticsearch araması | hayır |
| `SEARCH_ELASTICSEARCH_BASE_URL` | `http://127.0.0.1:9200` | arama açıksa | Elasticsearch adresi | hayır |
| `SEARCH_ELASTICSEARCH_ALIAS` | `catalog-products` | hayır | İndeks takma adı | hayır |
| `SEARCH_ELASTICSEARCH_USERNAME` | boş | kimlik doğrulama varsa | Kullanıcı | evet |
| `SEARCH_ELASTICSEARCH_PASSWORD` | boş | kimlik doğrulama varsa | Parola | evet |
| `SEARCH_ELASTICSEARCH_API_KEY` | boş | API anahtarı kullanılıyorsa | API anahtarı | evet |
| `SEARCH_ELASTICSEARCH_CONNECT_TIMEOUT_MILLIS` | `2000` | hayır | Bağlantı zaman aşımı | hayır |
| `SEARCH_ELASTICSEARCH_REQUEST_TIMEOUT_MILLIS` | `3000` | hayır | İstek zaman aşımı | hayır |
| `SEARCH_INDEX_REBUILD_ON_START` | `false` | hayır (yalnız bilinçli yeniden indeksleme) | Açılışta tam yeniden indeks | hayır |
| `SEARCH_INDEX_WORKER_ENABLED` | `false` | arama açıksa **evet** | Arama indeks outbox işçisi | hayır |
| `SEARCH_INDEX_POLL_DELAY_MS` | `3000` | hayır | Yoklama aralığı | hayır |
| `SEARCH_INDEX_LOCK_TIMEOUT_SECONDS` | `120` | hayır | Kilit süresi | hayır |
| `SEARCH_INDEX_BASE_BACKOFF_SECONDS` | `5` | hayır | Taban bekleme | hayır |
| `SEARCH_INDEX_MAX_BACKOFF_SECONDS` | `300` | hayır | Üst bekleme | hayır |
| `PREVIEW_CATALOG_SEED` | `false` | **hayır, kapalı kalmalı** | Demo katalog tohumu | hayır |
| `PREVIEW_CATALOG_SEED_ONCE` | `false` | **hayır, kapalı kalmalı** | Demo katalog tohumu (bir kez) | hayır |

### Ödeme sağlayıcısı

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `PAYMENT_PROVIDER` | `disabled` | gerçek sağlayıcı bağlanana kadar `disabled` | `disabled` hiçbir ödeme almaz. `fake` yalnız demo sağlayıcıdır ve `ACCOUNT_PREVIEW_MODE=true` olmadan veya `prod`/`production`/`live` profilinde açılmaz | hayır |
| `PAYMENT_FAKE_WEBHOOK_SECRET` | boş | üretimde kullanılmaz | Demo sağlayıcının webhook imza anahtarı (en az 32 karakter; yerelde başlatıcı üretir) | evet |
| `PAYMENT_FAKE_MAX_SKEW_SECONDS` | `300` | hayır | Demo webhook imzasındaki zaman damgası toleransı | hayır |

### ERP sipariş aktarımı (N15 iç hazırlık)

Ödenen her sipariş aynı transaction'da bir `order_export_jobs` kaydı açar; kayıt hiçbir koşulda kaybolmaz. Gerçek Netsis adapter'ı henüz yoktur (`DIS_BAGIMLILIK`: endpoint, kimlik doğrulama, firma/şube/depo, belge tipi, müşteri eşlemesi). Bu değişkenler adapter'dan bağımsız altyapıyı ayarlar.

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `ORDER_EXPORT_PROVIDER` | `disabled` | gerçek adapter ve EXT kanıtı olmadan `disabled` | `disabled` hiçbir aktarım yapmaz; işler "ERP bağlantısı yapılandırılmadı" notuyla sırada bekler, deneme hakkı yakılmaz. `fake` bellek içi demo ERP'dir ve `ACCOUNT_PREVIEW_MODE=true` olmadan veya `prod`/`production`/`live` profilinde açılmaz | hayır |
| `ORDER_EXPORT_WORKER_ENABLED` | `false` | gerçek adapter bağlanınca **evet** | Aktarım işçisi (SKIP LOCKED + kilit süresi; birden çok kopyada güvenli) | hayır |
| `CATALOG_EXPORT_WORKER_ENABLED` | `false` | **evet** | 20.000 SKU üstü katalog dışa aktarma işlerini işleyen işçi; kapalıyken işler kuyrukta bekler | hayır |
| `ORDER_EXPORT_WORKER_DELAY_MS` | `5000` | hayır | Yoklama aralığı | hayır |
| `ORDER_EXPORT_BATCH_SIZE` | `10` | hayır | Tur başına iş | hayır |
| `ORDER_EXPORT_MAX_ATTEMPTS` | `10` | hayır | En çok deneme; sonra iş `DEAD` olur ve `/erp-aktarim` ekranından elle yönetilir | hayır |
| `ORDER_EXPORT_LEASE_SECONDS` | `120` | hayır | İş kilidi süresi; süresi dolan iş "sonuç belirsiz" sayılıp yeniden gönderilmeden önce ERP'de dış anahtarla sorgulanır | hayır |
| `ORDER_EXPORT_BACKOFF_BASE_SECONDS` | `30` | hayır | Üstel geri çekilmenin ilk beklemesi (her denemede ikiye katlanır) | hayır |
| `ORDER_EXPORT_BACKOFF_MAX_SECONDS` | `3600` | hayır | Geri çekilme üst sınırı | hayır |
| `INVOICE_PROVIDER` | `disabled` | sandbox kanıtı olmadan `disabled` | E-fatura/e-arşiv belge sağlayıcısı portu. `disabled` hiçbir belge üretmez: kuyruktaki işler "Fatura sağlayıcısı yapılandırılmadı" notuyla bekler, deneme hakkı yakılmaz, "Fatura kes" 409 döner, müşteri indirme düğmesi görmez. `fake` bellek içi demo sağlayıcıdır (`DEMO…` numaralı, "ÖRNEK — GEÇERSİZ BELGE" damgalı yer tutucu PDF); `ACCOUNT_PREVIEW_MODE=true` olmadan veya `prod`/`production`/`live` profilinde açılmaz. Gerçek adapter yok | hayır |
| `INVOICE_AUTO_ISSUE` | `false` | sandbox kanıtından sonra karar | `true` iken ödeme sonrası fatura hazırlığı oluşunca belge işi otomatik kuyruğa alınır; `false` iken personel `/faturalar` ekranından "Fatura kes" der. Her iki yolda siparişe en fazla bir SALE belgesi oluşur | hayır |
| `INVOICE_CREDIT_AUTO_ISSUE` | `false` | sandbox kanıtından sonra karar | `true` iken başarıyla tamamlanan ürün iadesinin (RETURN) iade faturası, satış faturası zaten düzenlenmişse otomatik kuyruğa alınır; uygun değilse atlanır ve iade bozulmaz. İptal belgesi hiçbir zaman otomatik oluşmaz. `false` iken personel `/faturalar` ekranından "İade faturası düzenle" / "İptal belgesi düzenle" der. İade başına ve siparişe tek belge oluşur; `INVOICE_PROVIDER=disabled` iken kuyrukta bekler | hayır |
| `INVOICE_WORKER_ENABLED` | `false` | gerçek adapter bağlanınca **evet** | Fatura işçisi (SKIP LOCKED + kilit süresi). Zaman aşımı/belirsiz sonuçta yeniden göndermeden önce sağlayıcıda idempotency anahtarıyla sorgular | hayır |
| `INVOICE_WORKER_DELAY_MS` / `INVOICE_BATCH_SIZE` | `5000` / `10` | hayır | Yoklama aralığı, tur başına belge | hayır |
| `INVOICE_MAX_ATTEMPTS` | `10` | hayır | En çok deneme; sonra belge `DEAD` olur ve `/faturalar` ekranından "Yeniden dene" ile yönetilir. Sağlayıcı reddi (`REJECTED`) otomatik tekrarlanmaz | hayır |
| `INVOICE_LEASE_SECONDS` / `INVOICE_BACKOFF_BASE_SECONDS` / `INVOICE_BACKOFF_MAX_SECONDS` | `120` / `30` / `3600` | hayır | Kilit süresi ve üstel geri çekilme | hayır |
| `INVOICE_MAX_DOCUMENT_BYTES` | `5242880` | hayır | Veritabanında saklanan tek PDF/XML dosyası üst sınırı; aşan dosya kesilmez, reddedilir. Belgeler özel/kişisel olduğundan katalog görsel (S3/CDN) soyutlamasında değil `invoice_document_files` tablosunda tutulur | hayır |
| `CARRIER_PROVIDER` | `disabled` | gerçek adapter ve kargo firması sandbox kanıtı olmadan `disabled` | `disabled` iken "Kargoya ver" görünmez, kargo bilgisi sipariş ekranından elle girilir (mevcut akış). `fake` bellek içi demo kargodur (takip no `DEMO…`, "ÖRNEK — GEÇERSİZ ETİKET" yer tutucu PDF, herkese açık takip bağlantısı yok); `ACCOUNT_PREVIEW_MODE=true` olmadan veya `prod`/`production`/`live` profilinde açılmaz. Gerçek kargo adapter'ı yoktur | hayır |
| `CARRIER_WORKER_ENABLED` | `false` | gerçek adapter bağlanınca **evet** | Kargo kaydı işçisi (SKIP LOCKED + kilit süresi); kapalıyken "Kargoya ver" kayıtları PENDING kalır | hayır |
| `CARRIER_WORKER_DELAY_MS` | `5000` | hayır | Yoklama aralığı | hayır |
| `CARRIER_BATCH_SIZE` | `10` | hayır | Tur başına iş | hayır |
| `CARRIER_MAX_ATTEMPTS` | `8` | hayır | En çok deneme; sonra kayıt `DEAD` olur, depo/sipariş ekranından "Kargo kaydını yeniden dene" ile açılır | hayır |
| `CARRIER_LEASE_SECONDS` | `120` | hayır | İş kilidi süresi; süresi dolan iş "sonuç belirsiz" sayılıp yeniden oluşturulmadan önce kargo firmasında idempotency anahtarıyla sorgulanır | hayır |
| `CARRIER_BACKOFF_BASE_SECONDS` / `CARRIER_BACKOFF_MAX_SECONDS` | `30` / `3600` | hayır | Üstel geri çekilme başlangıcı ve üst sınırı | hayır |
| `CARRIER_SENDER_COMPANY_NAME` | boş | kargo açılınca **zorunlu** | Gönderici unvanı. Bilerek varsayılan yok; boşken `CARRIER_PROVIDER` `disabled` dışında uygulama açılmaz | hayır |
| `CARRIER_SENDER_ADDRESS_LINE` / `CARRIER_SENDER_DISTRICT` / `CARRIER_SENDER_CITY` / `CARRIER_SENDER_POSTAL_CODE` | boş | adres satırı ve şehir **zorunlu** | Gönderici adresi (işletmenin gerçek sevkiyat adresi) | hayır |
| `CARRIER_SENDER_PHONE` | boş | **zorunlu** | Gönderici telefonu | hayır |
| `CARRIER_FAKE_WEBHOOK_SECRET` | boş | üretimde **boş** | Yalnız demo sağlayıcı için en az 32 karakter; demo takip bildirimlerinin imzası. Gerçek firmanın imza sırrı ayrı ve gizli saklanır | **evet** |
| `CARRIER_FAKE_MAX_SKEW_SECONDS` | `300` | hayır | Demo bildirim imzası zaman toleransı | hayır |
| `PAYMENT_REFUND_WORKER_ENABLED` | `false` | gerçek sağlayıcı bağlanınca **evet** | İade işçisi: yeniden deneme, zaman aşımı sonrası sağlayıcıda anahtarla sorgulama, PENDING iadeleri yoklama. İstek anında gönderim her durumda eşzamanlıdır; sağlayıcı `disabled` iken işçi hiçbir şey yapmaz | hayır |
| `PAYMENT_REFUND_MAX_ATTEMPTS` | `12` | hayır | Sonra iade `needs_attention` olur, otomatik deneme durur; `/iadeler/<kod>` geçmişinden yetkili "Yeniden dene" yapar | hayır |
| `PAYMENT_REFUND_LEASE_SECONDS` / `_BACKOFF_BASE_SECONDS` / `_BACKOFF_MAX_SECONDS` / `_PENDING_POLL_SECONDS` / `_BATCH_SIZE` | `120` / `30` / `3600` / `60` / `10` | hayır | İade işçisi kilit süresi, üstel bekleme ve bekleyen iadeleri yoklama aralığı | hayır |
| `APPROVAL_REFUND_THRESHOLD` | `1000.00` | **iş kararı: işletme onaylamalı** | Bu tutarın (TRY) üzerindeki iade ikinci bir ADMIN/MANAGEMENT onayı bekler; iyi niyet iadeleri tutardan bağımsız her zaman onay ister | hayır |
| `APPROVAL_EXPIRY_HOURS` | `48` | hayır | Açık onay talebi bu süre sonunda `EXPIRED` olur ve uygulanmaz | hayır |
| `APPROVAL_STAFF_ACTIONS_ENABLED` | `false` | tek ADMIN'li kurulumda `false` | `true` iken personel parola sıfırlama ve ADMIN rolü verme anında uygulanmaz, onaya düşer. En az iki ADMIN/MANAGEMENT hesabı olmadan açmayın (kendi talebini onaylayamaz) | hayır |
| `APPROVAL_STALE_WARNING_HOURS` | `24` | hayır | Bu süreden uzun bekleyen onaylar `/sistem-durumu` "Onay bekleyenler" kartında uyarı verir | hayır |

### Hesap, e-posta, sepet, ödeme akışı

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `ACCOUNT_PREVIEW_MODE` | `false` | **kapalı kalmalı** | Önizleme/test erişimi | hayır |
| `ACCOUNT_EXPOSE_TEST_TOKENS` | `false` | **kapalı kalmalı** | Yanıtta doğrulama token'ı gösterir (yalnız yerel) | hayır |
| `ACCOUNT_SESSION_COOKIE_NAME` | `__Host-29harf_session` | hayır | Müşteri oturum çerezi | hayır |
| `ACCOUNT_COOKIE_SECURE` | `true` | **true** | Güvenli çerez | hayır |
| `ACCOUNT_SESSION_TTL_HOURS` | `168` | hayır | Oturum süresi | hayır |
| `ACCOUNT_VERIFICATION_TTL_MINUTES` | `30` | hayır | E-posta doğrulama süresi | hayır |
| `ACCOUNT_PASSWORD_RESET_TTL_MINUTES` | `20` | hayır | Parola sıfırlama süresi | hayır |
| `ACCOUNT_EMAIL_CHANGE_TTL_MINUTES` | `60` | hayır | E-posta değişikliği onay/iptal bağlantısı süresi | hayır |
| `ACCOUNT_EMAIL_CHANGE_MAX_ATTEMPTS` | `5` | hayır | Hesap başına e-posta değişikliği isteği sınırı (pencere başına, yanlış parola dahil; istemci adresi başına 4 katı) | hayır |
| `CUSTOMER_EMAIL_CHANGE_UNDO_HOURS` | `72` | hayır | Onaylanmış e-posta değişikliğinin ESKİ adresten tek kullanımlık bağlantıyla geri alınabileceği süre (saat, en çok 720). `0` geri almayı kapatır; bağlantı mailde yer almaz | hayır |
| `ACCOUNT_LOGIN_MAX_ATTEMPTS` | `6` | hayır | IP başına giriş denemesi | hayır |
| `ACCOUNT_LOGIN_EMAIL_MAX_ATTEMPTS` | `20` | hayır | E-posta başına giriş denemesi | hayır |
| `ACCOUNT_RESET_MAX_ATTEMPTS` | `5` | hayır | Sıfırlama isteği sınırı | hayır |
| `ACCOUNT_REGISTER_MAX_ATTEMPTS` | `5` | hayır | Kayıt sınırı | hayır |
| `ACCOUNT_IP_LOGIN_MAX_ATTEMPTS` | `150` | hayır | İstemci adresi başına toplam müşteri girişi denemesi (tüm e-postalar birlikte; e-posta+IP sınırına ek). Başarılı giriş bu sayacı sıfırlamaz. Ofis/NAT arkasındaki gerçek kullanıcılar için cömert; CI'da yükseltilir | hayır |
| `ACCOUNT_IP_REGISTER_MAX_ATTEMPTS` | `30` | hayır | İstemci adresi başına toplam kayıt isteği (zaten kayıtlı adresler dahil) | hayır |
| `ACCOUNT_IP_RESET_MAX_ATTEMPTS` | `30` | hayır | İstemci adresi başına toplam parola sıfırlama / doğrulama yeniden gönderme isteği | hayır |
| `ACCOUNT_RATE_WINDOW_MINUTES` | `15` | hayır | Hız sınırı penceresi | hayır |
| `ACCOUNT_RATE_BLOCK_MINUTES` | `15` | hayır | Engelleme süresi | hayır |
| `ACCOUNT_MAIL_ENABLED` | `false` | e-posta gönderilecekse **evet** | Hesap e-postaları | hayır |
| `ACCOUNT_MAIL_FROM` | boş | mail açıksa | Gönderen adres | hayır |
| `ACCOUNT_MAIL_STOREFRONT_BASE_URL` | boş | mail açıksa | Bağlantılarda kullanılan mağaza adresi | hayır |
| `MAIL_HOST` | boş | mail açıksa | SMTP sunucusu | hayır |
| `MAIL_PORT` | `587` | mail açıksa | SMTP portu | hayır |
| `MAIL_USERNAME` | boş | mail açıksa | SMTP kullanıcısı | evet |
| `MAIL_PASSWORD` | boş | mail açıksa | SMTP parolası | evet |
| `MAIL_SMTP_AUTH` | `true` | hayır | SMTP kimlik doğrulama | hayır |
| `MAIL_STARTTLS_ENABLE` | `true` | hayır | STARTTLS | hayır |
| `MAIL_STARTTLS_REQUIRED` | `true` | hayır | STARTTLS zorunlu | hayır |
| `MAIL_CONNECTION_TIMEOUT_MS` | `5000` | hayır | SMTP bağlantı zaman aşımı | hayır |
| `MAIL_READ_TIMEOUT_MS` | `5000` | hayır | SMTP okuma zaman aşımı | hayır |
| `MAIL_WRITE_TIMEOUT_MS` | `5000` | hayır | SMTP yazma zaman aşımı | hayır |
| `MAIL_PROVIDER` | `smtp` | hayır | E-posta taşıyıcısı: `smtp` (varsayılan), `dev-mailbox` (yalnız yerel/önizleme: gerçek e-posta göndermez, mesajlar yönetim panelinde "Geliştirme posta kutusu"nda görünür; `ACCOUNT_PREVIEW_MODE=true` gerekir, `prod`/`production`/`live` profilinde uygulama açılmaz) veya kayıtlı bir `HttpMailProvider` kimliği (depoda gerçek sağlayıcı yoktur). Canlıda `smtp` kalmalıdır. | hayır |
| `MAIL_DEV_MAILBOX_SIZE` | `100` | hayır | Geliştirme posta kutusunda bellekte tutulan son mesaj sayısı (en çok 1000) | hayır |
| `PRICING_SHIPPING_GROSS` | `79.90` | **evet** (işletme onaylı) | Kargo ücreti (KDV dahil) | hayır |
| `PRICING_FREE_SHIPPING_THRESHOLD` | `1500.00` | **evet** | Ücretsiz kargo eşiği | hayır |
| `PRICING_SHIPPING_VAT_RATE` | `20.00` | evet | Kargo KDV oranı | hayır |
| `CART_COOKIE_NAME` | `__Host-29harf_cart` | hayır | Sepet çerezi | hayır |
| `CART_COOKIE_SECURE` | `true` | **true** | Güvenli çerez | hayır |
| `CART_GUEST_TTL_DAYS` | `30` | hayır | Misafir sepeti süresi | hayır |
| `CART_MAX_LINE_QUANTITY` | `20` | hayır | Satır başına en çok adet | hayır |
| `CART_MAX_DISTINCT_ITEMS` | `100` | hayır | En çok farklı ürün | hayır |
| `CHECKOUT_TERMS_VERSION` | `UNCONFIGURED` | **evet** | Onaylanan satış sözleşmesi sürümü; `UNCONFIGURED` ile gerçek satış yapılmaz | hayır |
| `CHECKOUT_DRAFT_TTL_HOURS` | `24` | hayır | Ödeme taslağı süresi | hayır |
| `ORDER_RESERVATION_TTL_MINUTES` | `15` | evet (iş kararı) | Stok rezervasyon süresi | hayır |
| `ORDER_RECONCILIATION_BASE_BACKOFF_SECONDS` | `30` | hayır | Ödeme uzlaştırma taban bekleme | hayır |
| `ORDER_RECONCILIATION_MAX_BACKOFF_SECONDS` | `3600` | hayır | Üst bekleme | hayır |
| `ORDER_RECONCILIATION_MAX_ATTEMPTS` | `12` | hayır | En çok deneme; aşılırsa DEAD | hayır |
| `ORDER_RESERVATION_EXPIRY_WORKER_ENABLED` | `true` | **evet (açık kalmalı)** | Süresi dolan rezervasyonları serbest bırakır | hayır |
| `ORDER_RESERVATION_EXPIRY_POLL_DELAY_MS` | `30000` | hayır | Yoklama aralığı | hayır |
| `ORDER_RESERVATION_EXPIRY_BATCH_SIZE` | `50` | hayır | Tur başına kayıt | hayır |
| `ORDER_HISTORY_OPERATIONS_TOKEN` | boş | operasyon uç noktası kullanılacaksa | Sipariş geçmişi operasyon token'ı | evet |

### Bildirim, stok habercisi, personel

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `NOTIFICATION_WORKER_ENABLED` | `false` | e-posta açıksa **evet** | Bildirim outbox işçisi | hayır |
| `NOTIFICATION_WORKER_DELAY_MS` | `5000` | hayır | Yoklama aralığı | hayır |
| `NOTIFICATION_BATCH_SIZE` | `20` | hayır | Tur başına kayıt | hayır |
| `NOTIFICATION_MAX_ATTEMPTS` | `8` | hayır | En çok deneme; aşılırsa DEAD | hayır |
| `NOTIFICATION_BASE_BACKOFF_SECONDS` | `30` | hayır | Taban bekleme | hayır |
| `NOTIFICATION_MAX_BACKOFF_SECONDS` | `3600` | hayır | Üst bekleme | hayır |
| `STOCK_ALERT_WORKER_ENABLED` | `false` | stok habercisi + e-posta açıksa **evet** | Stok habercisi olay işçisi | hayır |
| `STOCK_ALERT_WORKER_DELAY_MS` | `5000` | hayır | Yoklama aralığı | hayır |
| `STOCK_ALERT_BATCH_SIZE` | `20` | hayır | Tur başına olay | hayır |
| `STOCK_ALERT_MAX_ACTIVE_PER_ACCOUNT` | `50` | hayır | Hesap başına etkin abonelik | hayır |
| `STOCK_ALERT_MAX_REQUESTS_PER_WINDOW` | `30` | hayır | İstek sınırı | hayır |
| `STOCK_ALERT_MAX_ATTEMPTS` | `8` | hayır | En çok deneme | hayır |
| `STOCK_ALERT_LEASE_SECONDS` | `120` | hayır | İş kilidi süresi | hayır |
| `PRICE_ALERT_WORKER_ENABLED` | `false` | fiyat alarmı + e-posta açıksa **evet** | Fiyat alarmı ("fiyatı düşünce haber ver") olay işçisi | hayır |
| `PRICE_ALERT_WORKER_DELAY_MS` | `5000` | hayır | Yoklama aralığı | hayır |
| `PRICE_ALERT_BATCH_SIZE` | `20` | hayır | Tur başına olay | hayır |
| `PRICE_ALERT_MAX_ACTIVE_PER_ACCOUNT` | `50` | hayır | Hesap başına etkin alarm | hayır |
| `PRICE_ALERT_MAX_REQUESTS_PER_WINDOW` | `30` | hayır | İstek sınırı | hayır |
| `PRICE_ALERT_MAX_ATTEMPTS` | `8` | hayır | En çok deneme | hayır |
| `PRICE_ALERT_LEASE_SECONDS` | `120` | hayır | İş kilidi süresi | hayır |
| `STAFF_SESSION_COOKIE_NAME` | `__Host-29harf_staff` | hayır | Personel oturum çerezi | hayır |
| `STAFF_COOKIE_SECURE` | `true` | **true** | Güvenli çerez | hayır |
| `STAFF_SESSION_TTL_HOURS` | `12` | hayır | Personel oturum süresi | hayır |
| `STAFF_LOGIN_MAX_ATTEMPTS` | `8` | hayır | IP başına giriş denemesi | hayır |
| `STAFF_LOGIN_EMAIL_MAX_ATTEMPTS` | `30` | hayır | E-posta başına giriş denemesi | hayır |
| `STAFF_IP_LOGIN_MAX_ATTEMPTS` | `60` | hayır | İstemci adresi başına toplam personel girişi denemesi (tüm e-postalar birlikte) | hayır |
| `STAFF_BOOTSTRAP_EMAIL` | boş | ilk kurulumda | İlk yönetici e-postası; ilk girişten sonra kaldırılması önerilir | hayır |
| `STAFF_BOOTSTRAP_PASSWORD` | boş | ilk kurulumda | İlk yönetici parolası; ilk girişten sonra kaldır, parolayı değiştir | evet |
| `STAFF_BOOTSTRAP_RESET_EXISTING_PASSWORD` | `false` | **kapalı kalmalı** | Var olan yöneticinin parolasını ezer (acil durum) | hayır |
| `STAFF_BOOTSTRAP_RESET_2FA` | `false` | **kapalı kalmalı** | `STAFF_BOOTSTRAP_EMAIL` hesabının iki adımlı doğrulamasını ve kurtarma kodlarını siler, oturumlarını kapatır (denetim kaydı `STAFF_BOOTSTRAP_2FA_RESET`). Son ADMIN cihazını ve kurtarma kodlarını kaybettiyse acil durum yoludur; işlem sonrası kapatın | hayır |
| `STAFF_TOTP_ENCRYPTION_KEY` | boş | **evet, 2FA kullanılacaksa** | TOTP sırlarını (AES-256-GCM) ve kurtarma kodu özetlerini (HMAC-SHA-256) koruyan anahtar: 32 rastgele baytın Base64'ü (`openssl rand -base64 32`). **Varsayılanı yoktur.** `prod`/`production`/`live` profilinde anahtar yoksa kurulum kapalıdır ve `STAFF_2FA_REQUIRED_ROLES` doluysa API açılmaz. Geliştirme/test profillerinde anahtar yoksa her açılışta geçici anahtar üretilir ve uyarı loglanır (sırlar yeniden başlatmada okunamaz olur; yalnız yerel kullanım). Anahtarı doğrudan değiştirmek mevcut kayıtları okunamaz yapar; döndürmek için eski anahtarı `STAFF_TOTP_ENCRYPTION_KEY_PREVIOUS` içine taşıyın. Repoya, loga ve ekran görüntüsüne yazmayın | **evet** |
| `STAFF_TOTP_ENCRYPTION_KEY_PREVIOUS` | boş | hayır (yalnız anahtar döndürürken) | Virgülle ayrılmış eski anahtarlar (Base64, 32 bayt); **yalnız okuma** içindir, yeni veri hep güncel anahtarla yazılır. Güncel anahtar olmadan verilirse API açılmaz. Döndürme: (1) yeni anahtarı `STAFF_TOTP_ENCRYPTION_KEY`'e, eskisini `..._PREVIOUS`'a koyun; (2) personel girişte (TOTP veya kurtarma kodu) sırrı kendiliğinden güncel anahtarla yeniden şifrelenir; (3) hiç girmeyenler için ADMIN `POST /api/v1/admin/staff/two-factor-rekey` ile önce deneme (`dryRun=true`, varsayılan, yalnız okur) sonra gerçek çalıştırma yapar; (4) rapordaki `unreadable` 0 olunca eski anahtar listeden çıkarılır. Hangi anahtarla yazıldığı satırda parmak izi olarak saklanır; listede olmayan anahtarın kayıtları okunmaz (kapalı hata, 503). **Kurtarma kodu özetleri geri hesaplanamaz:** eski anahtarla üretilmiş kodlar `..._PREVIOUS` listesinde kaldığı sürece çalışır; eski anahtarı çıkarmadan önce `recoveryCodeAccountsToRegenerate` sayısındaki personelin kodlarını yenileyin (V48 öncesi kodların anahtarı bilinmediğinden bu sayıya dahildir) | **evet** |
| `STAFF_TOTP_REKEY_ENABLED` | `false` | hayır | Toplu yeniden şifreleme uç noktasının yazmasına izin verir; kapalıyken yalnız `dryRun=true` çalışır, gerçek çalıştırma 409 verir. Çalıştırma denetim kaydına (`STAFF_2FA_REKEY`, yalnız sayılar) yazılır. İş bittikten sonra kapatın | hayır |
| `STAFF_2FA_REQUIRED_ROLES` | boş | **öneri: `ADMIN,MANAGEMENT`** | Virgülle ayrılmış roller; bu rollerden birine sahip personel iki adımlı doğrulamayı kurmadan panelin hiçbir bölümünü kullanamaz (yalnız `/guvenlik` kurulumu, parola değişimi ve çıkış açık; sunucu `TWO_FACTOR_ENROLMENT_REQUIRED` ile 403 verir) ve kapatamaz. Boş = herkes için isteğe bağlı. Açmadan önce `STAFF_TOTP_ENCRYPTION_KEY`'i verin ve en az iki ADMIN'in kurulumunu tamamlayın | hayır |
| `STAFF_2FA_ISSUER` | `STORE_BRAND_NAME` | hayır | Doğrulama uygulamasında görünen yayıncı adı. Değişirse daha önce kurulmuş kimlik doğrulayıcı kayıtları eski adı gösterir | hayır |
| `STAFF_2FA_MAX_ATTEMPTS` | `5` | hayır | İkinci adımda hesap başına (ve bilet başına) yanlış kod sınırı (3-20). Aşılınca bilet yanar, hesap `ACCOUNT_RATE_BLOCK_MINUTES` boyunca doğru kodla bile kilitli kalır | hayır |
| `STAFF_2FA_CHALLENGE_MINUTES` | `5` | hayır | Parola doğrulandıktan sonra ikinci adım biletinin ömrü (1-15 dk) | hayır |

### Satış kanalı ürün akışları (N23)

Ayrıntı: [N23_SATIS_KANALLARI.md](../gpt-5.6/N23_SATIS_KANALLARI.md). Akış `FEED_GOOGLE_MERCHANT_ENABLED=true` **ve** geçerli `FEED_PUBLIC_BASE_URL` olmadan yoktur (404).

| Değişken | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|
| `FEED_GOOGLE_MERCHANT_ENABLED` | `false` | akış istenirse `true` | Google Merchant Center ürün akışını açar | hayır |
| `FEED_PUBLIC_BASE_URL` | **boş (varsayılan yok)** | akış açıksa **evet** | Mağazanın herkese açık kökü (`https://...`); ürün ve görsel bağlantıları bununla mutlak yapılır. Boş/geçersizse akış kapalı kalır. Yol kısmı atılır | hayır |
| `FEED_GOOGLE_MERCHANT_TOKEN` | boş | önerilir | Doluysa akış `?token=` ister (yanlış/eksik: 403). Boşsa akış herkese açıktır (zaten herkese açık katalog verisidir). URL'de taşındığı için erişim günlüklerinde görünebilir; Merchant Center'a yazılacak adresin parçasıdır | evet |
| `FEED_CACHE_SECONDS` | `900` | hayır | Üretilen akışın bellekte tutulma süresi (60–86400). Fiyat/stok değişimi Google'a en çok bu kadar gecikmeyle yansır | hayır |
| `FEED_MAX_ITEMS` | `50000` | hayır | Akıştaki en çok SKU; aşan SKU'lar dışarıda sayılır (`MAX_ITEMS_EXCEEDED`) ve panelde uyarı çıkar | hayır |
| `FEED_STORE_NAME` | `STORE_BRAND_NAME` | hayır | Akış kanal başlığı | hayır |

## Mağaza ve panel (Next.js)

| Değişken | Servis | Varsayılan | Üretimde zorunlu | Amaç | Secret |
|---|---|---|---|---|---|
| `COMMERCE_API_SERVER_URL` | storefront, admin | `COMMERCE_API_BASE_URL` sonra `http://127.0.0.1:8081` | **evet** | BFF'nin API'ye ulaştığı adres (özel ağ tercih edilir) | hayır |
| `COMMERCE_API_BASE_URL` | storefront, admin | `http://127.0.0.1:8081` | `COMMERCE_API_SERVER_URL` yoksa | Yedek API adresi | hayır |
| `STOREFRONT_CATALOG_SOURCE` | storefront | `api` | **`api` (veya boş)**; `fixture` yalnız demo/test | `fixture` demo katalog kullanır, gerçek veri değildir | hayır |
| `STORE_BRAND_NAME` | storefront, admin (sunucu) | `NEXT_PUBLIC_STORE_BRAND_NAME` sonra `Örnek Mağaza` | hayır (gerçek ad belli olunca **evet**) | Mağaza/panel başlığı, meta, JSON-LD Organization, üst bilgi/alt bilgi, bakım sayfası, PDF/XLSX ve etiket başlıkları, değerlendirme/soru yazarı. Öncelik: `STORE_BRAND_NAME` > `NEXT_PUBLIC_STORE_BRAND_NAME` > varsayılan (`packages/ui/src/brand.ts`). Java tarafı ile aynı değeri kullan | hayır |
| `NEXT_PUBLIC_STORE_BRAND_NAME` | storefront, admin (derleme) | boş | `next build` sırasında tarayıcı paketlerine gömülür; istemci bileşenleri yalnız bunu görür. Sunucu/istemci metni ayrışmasın diye `STORE_BRAND_NAME` ile **aynı değeri** ver. Docker'da `--build-arg NEXT_PUBLIC_STORE_BRAND_NAME=...` | hayır |
| `STORE_BRAND_SHORT_NAME`, `NEXT_PUBLIC_STORE_BRAND_SHORT_NAME` | storefront, admin | marka adı | Başlık içindeki dar yer (logo yanındaki yazı); aynı öncelik sırası | hayır |
| `STORE_BRAND_INITIALS`, `NEXT_PUBLIC_STORE_BRAND_INITIALS` | storefront, admin | addan türetilir (ilk iki sözcüğün baş harfi; "Örnek Mağaza" için `ÖM`) | Üretilen marka işareti (en çok 3 harf); aynı öncelik sırası | hayır |
| `STOREFRONT_MAINTENANCE_MODE` | storefront | kapalı | hayır | `true` iken mağaza bakım sayfası gösterir | hayır |
| `STOREFRONT_VITALS_SAMPLE_RATE` | storefront | `0.05` | hayır | Saha web vitals (N20) örnekleme oranı: sayfa yüklemelerinin bu kesri ölçer ve gönderir. `0` kapatır, `1` hepsini ölçer; geçersiz değer varsayılana düşer. Çalışma zamanı değeridir, yeniden derleme gerekmez | hayır |
| `STOREFRONT_CSP_MODE` | storefront | `enforce` | hayır | Content-Security-Policy (istek başına nonce, `proxy.ts`): `enforce` uygular, `report-only` yalnız raporlar (ihlaller tarayıcı konsolunda), `off` kapatır. Çalışma zamanı değeri | hayır |
| `STOREFRONT_CSP_MEDIA_ORIGINS` | storefront | boş (`CATALOG_MEDIA_CDN_BASE_URL` varsa o) | **medya CDN'i kullanılıyorsa evet** | `img-src`/`media-src` için virgülle ayrılmış ek kökenler (S3/CDN görsel sunucusu). Yalnız http(s) kökeni kabul edilir; yol atılır. Ürün görselleri farklı bir alan adından geliyorsa burada olmalıdır, yoksa görseller engellenir | hayır |
| `STOREFRONT_CSP_CONNECT_ORIGINS` | storefront | boş | hayır | `connect-src` için ek kökenler (aynı kökene giden BFF ve web vitals işareti zaten serbest) | hayır |
| `STOREFRONT_CSP_FORM_ACTION_ORIGINS` | storefront | boş | gerçek ödeme sağlayıcısı formla yönlendirirse | `form-action` için ek kökenler (barındırılan ödeme sayfası) | hayır |
| `STOREFRONT_CSP_REPORTING` | storefront | `false` | hayır | `true` ise politikaya `report-uri /api/csp-report` ve `report-to csp-endpoint` eklenir, yanıtta `Reporting-Endpoints` başlığı gönderilir. İhlaller mağaza sunucusunun loguna `csp_violation` JSON satırı olarak yazılır (yalnız direktif, engellenen kaynağın ve betiğin **kökeni**, sayfanın ilk yol parçası, kip, satır/sütun; tam URL, sorgu, betik örneği, referrer, IP ve tarayıcı bilgisi yazılmaz). Süreç başına dakikada 120 satır; fazlası bir sonraki dakikada tek `csp_violation_dropped` satırıyla sayılır. Commerce API'ye iletilmez. | hayır |
| `ADMIN_CSP_MODE` | admin | `enforce` | hayır | Panel için aynı (`enforce` / `report-only` / `off`) | hayır |
| `ADMIN_CSP_MEDIA_ORIGINS` | admin | boş (`CATALOG_MEDIA_CDN_BASE_URL` varsa o) | medya CDN'i kullanılıyorsa evet | Panel görselleri için `img-src`/`media-src` ek kökenleri | hayır |
| `ADMIN_CSP_CONNECT_ORIGINS` | admin | boş | hayır | `connect-src` için ek kökenler | hayır |
| `ADMIN_CSP_REPORTING` | admin | `false` | hayır | Panel için aynı raporlama (`/api/csp-report`, `app: "admin"`) | hayır |
| `PORT` | storefront (3000), admin (3001) | platform verir | Platform verir | Dinleme portu | hayır |
| `LOCAL_CHECK_PHASE` | yalnız yerel e2e | boş | hayır | Yerel kabul testi aşaması; canlıda yok | hayır |

**CSP.** Politika `script-src 'self' 'nonce-…' 'strict-dynamic'` (betikte `unsafe-inline` yok), `style-src 'self' 'nonce-…'` (satır içi `style=""` öznitelikleri yalnız `style-src-attr` ile serbest), `object-src 'none'`, `base-uri 'self'`, `frame-ancestors 'self'`. Nonce bütün sayfaların istek başına işlenmesini gerektirir (kök layout `force-dynamic`); önbelleğe alınan/statik sayfa nonce alamaz. Geliştirme modunda (`next dev`) React için `unsafe-eval` eklenir. Yeni bir harici alan adı (CDN, ödeme, analitik) eklenirken ilgili `*_CSP_*` değişkeni güncellenmelidir; önce `report-only` ile denenebilir.

İstek korelasyonu: BFF'ler (`apps/*/lib/upstream-headers.ts`) API'ye `X-Request-Id` iletir (geçerliyse gelen, değilse yeni UUID). API aynı değeri MDC `requestId` anahtarıyla loglara yazar ve yanıt başlığında döndürür; JSON loglarda ECS biçiminde `requestId` alanı olarak görünür.

## Canlıda hangi worker'lar açık olmalı

Worker'lar aynı API sürecinde çalışır. Aynı veritabanına bağlı birden fazla API kopyası güvenlidir (`FOR UPDATE SKIP LOCKED` / kilit süreleri), ancak her işçi için sahipliği tek yerde kaydet.

- [ ] `ORDER_RESERVATION_EXPIRY_WORKER_ENABLED=true` — varsayılan açık; kapatmak ödeme beklemeyen siparişlerin stokunu tutar. Sistem durumu sayfasındaki "Süresi geçen rezervasyonlar" kartı bunu izler.
- [ ] `CATALOG_SYNC_WORKER_ENABLED=true` — **yalnız** doğrulanmış Netsis sözleşmesi ve `NETSIS_DRIVER` hazır olduğunda. Gerçek Netsis bilgisi yokken `false` kalır; bu durum "tamamlandı" sayılmaz.
- [ ] `SEARCH_INDEX_WORKER_ENABLED=true` — `SEARCH_ELASTICSEARCH_ENABLED=true` ile birlikte. Kapalıyken arama outbox'ı birikir.
- [ ] `NOTIFICATION_WORKER_ENABLED=true` — `ACCOUNT_MAIL_ENABLED=true` ve SMTP ayarlarıyla birlikte; yoksa doğrulama/sipariş e-postaları gönderilmez.
- [ ] `CATALOG_EXPORT_WORKER_ENABLED=true` — büyük katalog dışa aktarımları için; kapalıyken 20.000 SKU üstü istekler kuyrukta bekler
- [ ] `STOCK_ALERT_WORKER_ENABLED=true` — e-posta çalışıyorsa; aksi halde "gelince haber ver" olayları birikir.
- [ ] `PRICE_ALERT_WORKER_ENABLED=true` — e-posta çalışıyorsa; aksi halde "fiyatı düşünce haber ver" olayları birikir (`/sistem-durumu` "Fiyat alarmı olayları" kartı bekleyen/DEAD sayısını gösterir). Yalnız katalog genel fiyatındaki (`public_price`) düşüşler tetikler; kupon/kampanya indirimleri sepet düzeyindedir ve alarmı tetiklemez.
- [ ] `PAYMENT_PROVIDER` gerçek sağlayıcı adapter'ı ve sandbox kanıtı olmadan `disabled` kalır; `fake` canlıda açılamaz. Ödeme uzlaştırma işleri için worker yoktur; `/odeme-uzlastirma` ekranından "Yeniden dene" / "Çözüldü" ile yönetilir.
- [ ] `ORDER_EXPORT_WORKER_ENABLED=true` + `ORDER_EXPORT_PROVIDER` — **yalnız** gerçek Netsis adapter'ı, test belgesi ve timeout/tekrar kurtarma EXT kanıtı hazır olduğunda. O zamana kadar `disabled` kalır: ödenen siparişler `order_export_jobs` içinde sırada bekler, `/sistem-durumu` "ERP sipariş aktarımı" kartı uyarı gösterir ve `/erp-aktarim` ekranından izlenir. `fake` canlıda açılamaz.
- [ ] `INVOICE_PROVIDER` / `INVOICE_WORKER_ENABLED` / `INVOICE_AUTO_ISSUE` / `INVOICE_CREDIT_AUTO_ISSUE` — sandbox kanıtı (başarılı belge, reddedilen belge, ağ zaman aşımı, duplicate istek, müşteri sahipliği, iptal/iade) olmadan **kapalı kalır** (`disabled`). Netsis mi entegratör mü fatura keseceği kararı ve yetkili API sözleşmesi gelmeden gerçek adapter yazılmaz. `fake` canlıda açılamaz. `/sistem-durumu` "Fatura belgeleri" kartı bekleyen/DEAD belgeleri gösterir.
- [ ] `CARRIER_PROVIDER` + `CARRIER_WORKER_ENABLED=true` + `CARRIER_SENDER_*` — **yalnız** seçilen kargo firmasının gerçek adapter'ı, firma sandbox'ında oluşturma/etiket/iptal/takip-webhook ve zaman aşımı kurtarma EXT kanıtı hazır olduğunda. Etiket biçimi, servis kodları, imza şeması ve takip sözlüğü firmanın kendi belgesinden gelir; uydurulmaz. O zamana kadar `disabled` kalır ve kargo bilgisi elle girilir. Webhook adresi `POST /api/v1/carriers/webhooks/<provider>`; `fake` canlıda açılamaz.
- [ ] Açılışta kapalı kalması gerekenler: `PREVIEW_CATALOG_SEED*`, `ACCOUNT_PREVIEW_MODE`, `ACCOUNT_EXPOSE_TEST_TOKENS`, `STAFF_BOOTSTRAP_RESET_EXISTING_PASSWORD`, `STAFF_BOOTSTRAP_RESET_2FA`, `SEARCH_INDEX_REBUILD_ON_START`.
- [ ] Personel iki adımlı doğrulaması: `STAFF_TOTP_ENCRYPTION_KEY` verildi ve güvenli saklanıyor; ADMIN/MANAGEMENT hesapları `/guvenlik` ekranından kurulumu tamamladı ve kurtarma kodlarını kaydetti; ardından `STAFF_2FA_REQUIRED_ROLES=ADMIN,MANAGEMENT`. `APPROVAL_STAFF_ACTIONS_ENABLED=true` ise başka bir personelin 2FA sıfırlaması da ikinci kişi onayına düşer.
- [ ] Doğrulama: yayın sonrası `/sistem-durumu` sayfasında tüm kartlar "Normal"; `METRICS_TOKEN` ile `/actuator/prometheus` yanıt veriyor ve `commerce_system_backlog` gauge'ları görünüyor.

İlgili belgeler: [Yerel kullanım](YEREL_KULLANIM.md), [N21 canlı veritabanı kabulü](../gpt-5.6/N21_CANLI_VERITABANI.md).

## Hesap ve personel güvenliği notları (6. tur)

**Kayıtta hesap numaralandırma (7. tur).** Zaten kayıtlı bir e-postayla kayıt, yeni kayıtla aynı yanıtı verir (201, `{accepted: true}`; yanıtta hesap yoktur). Adres sahibine e-posta gider: doğrulanmış hesaba "bu adresle zaten hesabın var" ve parola yenileme bağlantısı, doğrulanmamış hesaba yeni doğrulama bağlantısı; adres başına hız sınırı penceresinde (`ACCOUNT_RATE_WINDOW_MINUTES`) en çok bir kez, böylece form bir posta kutusunu doldurmak için kullanılamaz. Giriş, parola sıfırlama ve doğrulama yeniden gönderme yanıtları zaten tekdüzedir; kayıtta ve girişte bilinmeyen/bilinen adres için bcrypt maliyeti eşitlenir. Yalnız `ACCOUNT_EXPOSE_TEST_TOKENS=true` (önizleme/test) iken, yeni kayıtta dönen test doğrulama token'ı mevcut adreste dönmez ve e-posta kuyruğa yazılmaz; üretimde bu mod engellidir.

**IP başına toplam hız sınırları (7. tur).** E-posta+IP ve e-posta başına sınırlara ek olarak istemci adresi başına (tüm e-postalar birlikte) müşteri girişi (`ACCOUNT_IP_LOGIN_MAX_ATTEMPTS`, 150), kayıt (`ACCOUNT_IP_REGISTER_MAX_ATTEMPTS`, 30), parola sıfırlama ve doğrulama yeniden gönderme (`ACCOUNT_IP_RESET_MAX_ATTEMPTS`, 30) ve personel girişi (`STAFF_IP_LOGIN_MAX_ATTEMPTS`, 60) sayılır; pencere ve engelleme süresi `ACCOUNT_RATE_WINDOW_MINUTES` / `ACCOUNT_RATE_BLOCK_MINUTES`. İstemci adresi `COMMERCE_TRUSTED_PROXIES` ile çözülür; vekil listesi geniş bırakılırsa `X-Forwarded-For` ile atlatılabilir. Başarılı giriş bu sayaçları sıfırlamaz. CI ve yerel compose tek IP'den çok kayıt yaptığı için bu sınırları 100000'e çıkarır; üretim varsayılanları gevşetilmez.

**Müşteri oturum listesi (Hesabım > Hesap güvenliği).** Liste yalnız çağıranın kendi oturumlarını verir (sahiplik SQL koşulundadır; başka hesabın oturum numarası 404 döner). Yanıt yalnız şu alanları taşır: oturum numarası, açılış ve son kullanım zamanı, bitiş zamanı, "Bu cihaz" işareti ve cihaz özeti. Cihaz özeti User-Agent'tan yalnız "Tarayıcı · İşletim sistemi" ailesine indirgenir (örn. "Chrome · Windows"); ham User-Agent, sürüm numarası ve **IP adresi hiç saklanmaz ve gösterilmez** (kaba konum ipucu da verilmez: yanlış güven verir, IP saklamayı gerektirir). Oturum belirteci sunucudan çıkmaz; veritabanında yalnız SHA-256 özeti vardır. Tek oturum kapatma ve "diğer tüm cihazlardaki oturumları kapat" yetkisi yalnız sahibindedir.

**E-posta değişikliğini geri alma.** Eski adresteki bağlantı kullanılınca adres geri yüklenir, tüm oturumlar kapatılır ve **mevcut parola geçersiz kılınır** (rastgele, hiç açıklanmayan bir özetle değiştirilir): hesaba yalnız aynı e-postayla giden parola sıfırlama bağlantısı tamamlanınca girilebilir. Gerekçe: geri alma, hesabın ele geçirilmiş olabileceği anlamına gelir.

**Personel iki adımlı doğrulama (TOTP, RFC 6238).** SHA-1, 6 hane, 30 sn adım (tüm doğrulama uygulamalarıyla uyumlu), ±1 adım saat sapması. Aynı adım ikinci kez kabul edilmez (yeniden oynatma koruması; kurulumu onaylayan kod da tüketilmiş sayılır). Kurulum parola yeniden girilerek başlar, ilk geçerli kodla onaylanır; o ana dek giriş değişmez. 10 kurtarma kodu yalnız bir kez gösterilir, yalnız anahtarlı özetleri saklanır ve her biri bir kez geçer. Giriş iki adımdır: doğru parola yalnız kısa ömürlü, tek kullanımlık bir bilet verir (oturum çerezi verilmez); oturum ikinci adım geçilince açılır. Yanlış kod sınırı bilet ve hesap başınadır (`STAFF_2FA_MAX_ATTEMPTS`); parolayı bilen biri kodu kaba kuvvetle deneyemez, ancak hesabı geçici kilitleyebilir (kabul edilmiş ödünleşim). Tüm ADMIN'ler kilitlenirse `STAFF_BOOTSTRAP_RESET_2FA` acil yoludur. Uygulama kütüphanesi kullanılmaz: RFC 6238/4226 test vektörleriyle doğrulanan küçük bir uygulama vardır.
