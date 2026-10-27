# Gerçek satış öncesi veritabanı ve yayın kabulü

İnceleme: 27 Eylül 2026, başlangıç main `f4afd495dcdf2ef4357b6e10722e672b41d0e3a0`. Bu belge N21/N22'yi tamamlandı saymaz. Kod incelemesi ve otomatik test ile gerçek production altyapı kabulü ayrı kanıtlardır. Bu turda canlı veritabanına bağlanılmadı, veri taşınmadı veya silinmedi.

## Karar

PostgreSQL/Flyway mevcut satış mimarisine uygundur; sorun yaşamayacağımız garantisi verilemez. Bugünkü demo ve CI başarısı gerçek satış onayı değildir. Aşağıdaki kapılar kanıtlanmadan gerçek ödeme ve sipariş akışı açılmaz. Şirketin mevcut B2B sistemi, B2C veritabanından ayrı kalır; cari/bayi kayıtları ve özel fiyatlar aktarılmaz.

## Kodda görülenler ve bu turun düzeltmesi

| Konu | Somut bulgu | İşlem / kalan kanıt |
|---|---|---|
| PostgreSQL kalıcılığı | `infra/compose.dev.yml` PostgreSQL 18 için eski `/var/lib/postgresql/data` mount'unu kullanıyordu | `/var/lib/postgresql` ve ayrı `commerce_postgres18` volume'u. Mevcut veriye otomatik geçiş yapılmaz; önce infra rehberindeki yedek/restore |
| Yerel portlar | DB, Redis ve Elasticsearch portları tüm host arayüzlerine açılıyordu | Yalnız `127.0.0.1`; bu compose yine production şablonu değildir |
| Migration | V1–V12 Flyway dosyaları ve `spring.flyway.enabled=true` mevcut | Eski migration'lar değiştirilmedi. Gerçek veri kopyasında yeni release ile yükseltme/geri dönüş provası gerekli |
| Ortam ayrımı | `application.yml` yerel `commerce` bağlantı varsayılanları içeriyor | Production DB_URL/USERNAME/PASSWORD secret store'dan açıkça verilmeli; yerel değerler üretime taşınmamalı |
| Demo sınırı | Preview/test-token/catalog-seed varsayılanları false; Netsis sürücüsü disabled | Production'da etkin değerler ayrıca kontrol edilmeli; varsayılan, çalışan ortamın kanıtı değildir |
| Yedekleme | Repo içindeki dev volume bir yedek değildir | Sağlayıcı yedeği, harici korumalı kopya, restore ve alarm kanıtı gerekli |
| Gerçek veri / ERP | Gerçek firma/depo/fiyat listesi ve desteklenen Netsis bağlantısı bu turda doğrulanmadı | Kimlik/adet/birim/fiyat/KDV eşlemesi ve idempotent sipariş aktarımı işletmeyle kabul edilmeli |
| Açık incelemeler | Başlangıçta #23 düzeltme ve #24 yol haritası PR'ları açıktı | Güncel main ile farkları uzlaştırılmalı; açık PR veya eski rapor tamamlanmış düzeltme sayılmaz |

Resmî kaynak: [Docker PostgreSQL image PGDATA açıklaması](https://hub.docker.com/_/postgres#pgdata), 27 Eylül 2026'da doğrulandı. PostgreSQL 18'in PGDATA yolu `/var/lib/postgresql/18/docker`, volume kökü `/var/lib/postgresql` olur. Major sürüm yükseltmesi yalnız image etiketi veya mount değiştirerek yapılmaz.

## Sıralı yayın kapıları

| Kapı | Yapılacak iş | Kabul kanıtı / sahibi |
|---|---|---|
| 1. Ortam envanteri | Production ve staging ayrı DB, secret, bucket, ödeme hesabı ve domain kullansın. DB sürümü, gerçek data directory, bağlı kalıcı disk, kapasite, bağlantı limiti kaydedilsin | Operasyon: maskelenmiş ayar özeti; deployment sonrasında aynı DB kimliği ve kayıt sayıları |
| 2. Yedek ve kurtarma | Otomatik zamanlama, başarısız yedek alarmı, şifreli harici kopya, erişim sınırı ve retention belirle. İşletme RPO (kabul edilen veri kaybı süresi) ve RTO (geri dönüş süresi) hedefini onaylasın | Operasyon: yedek zamanı/checksum, restore başlangıç-bitiş, ölçülen RPO/RTO. Sipariş alan sistem için yalnız günlük yedek yeterli varsayılmasın; sağlayıcı PITR/WAL desteği değerlendirilsin |
| 3. Restore + migration | Production'a yazmadan, ayrı staging DB'de maskelenmiş güncel veri kopyasını geri yükle; release candidate'ı çalıştırıp Flyway migration'larını uygula | Backend + operasyon: Flyway history/checksum başarıları; kritik satır sayıları, tutarlar, FK/unique bütünlüğü ve uygulama okuma testleri |
| 4. Yeniden başlatma | Staging API deployment ve DB container/instance replacement provasını gerçekleştir; doğru kalıcı diskin yeniden bağlandığını doğrula | Aynı test müşteri/adres/sepet/sipariş kaydının ve toplamlarının işlem öncesi/sonrası eşleşmesi |
| 5. Netsis eşlemesi | B2C kamu fiyat listesi, KDV dahil/hariç tutar, SKU, varyant, depo ve paket/adet/ondalıklı birim dönüşümünü belirle | En az farklı birim/KDV/stoğa sahip örnekler için şirketin beklenen sonuçlarıyla birebir eşleşme; tekrar aktarımda ikinci ürün/sipariş oluşmaması |
| 6. Satış tutarlılığı | Son stok yarışı, aynı ödeme callback'inin tekrarı, geç callback, kupon limit yarışı, süresi dolan rezervasyon ve başarısız ERP aktarımı | API/DB entegrasyon testleri ve gerçek sağlayıcı sandbox kanıtı; outbox/reconciliation/expiry işlerinin gerçekten çalışması ve alarmı |
| 7. Güvenli üretim ayarları | DB private network/TLS sağlayıcı gereğine göre; en az yetki, secret rotasyonu, güvenli cookie, doğru domain/origin; seed/test token kapalı | Yapılandırma değerlerini sızdırmadan deployment kontrolü; sağlık uç noktası tek başına yeterli sayılmaz |
| 8. Satış açılışı | Aynı commit ile kayıt → ödeme → Netsis → kargo → iade/refund zinciri; destek/iade/satış metinleri | N22 kabul kaydı, bloklayıcı hata bulunmaması ve işletmenin yayın kararı |

## Restore provası: üretime yazmadan

Aşağıdaki komutlar **bu turda production üzerinde çalıştırılmadı**. Veritabanı sorumlusu önce kaynak/hedef kimliğini doğrular. Ayrı erişim rolleri ve `.pg_service.conf` servisleri `h29_source` (yedek kaynağı) ile `h29_restore` (boş staging hedefi) olarak önceden oluşturulur. Parola CLI argümanına veya repoya yazılmaz. `pg_dump` istemcisi kaynak major sürümünden eski olmamalıdır.

```bash
# Yalnız kimliği doğrulanmış kaynak; çıktı özel yedekleme dizininde tutulur.
umask 077
pg_dump --dbname='service=h29_source' --format=custom --file=commerce-release.dump
pg_restore --list commerce-release.dump > commerce-release.contents.txt
sha256sum commerce-release.dump > commerce-release.sha256

# Yalnız yeni, boş ve production'dan ayrı staging hedefi.
# --clean/--create kullanılmaz; var olan hedefi silmek veya ezmek amaçlanmaz.
pg_restore --dbname='service=h29_restore' --no-owner --no-privileges \
  --exit-on-error --single-transaction commerce-release.dump
```

DB dump global roller/sağlayıcı konfigürasyonu veya S3 görsellerini yedeklemez. Staging sahibi/yetkileri ayrı kurulur; nesne depolama sürümleme/yedekleri ayrıca denenir. E-posta, ödeme, Netsis ve kargo gibi dış mutasyonlar restore ortamında sandbox veya kapalı olmalı; eski outbox işleri gerçek alıcılara tekrar gönderilmemeli. Üretim verisi kullanılırsa erişim ve maskeleme operasyonun sorumluluğundadır; müşteri verileri CI artifact'ına konulmaz.

Önce restore edilmiş kopyanın kaynak snapshot ile sayım/tutar eşitliğini, sonra yeni release migration'ı sonrası beklenen değişiklikleri kontrol et. Canlı yazımlar sürüyorsa farklı anlarda alınan sayımların birebir eşleşmesi beklenmez: kaynak snapshot zamanını kullan veya son geçişte kontrollü yazma durdurma uygula. Kontrol listesi:

- `flyway_schema_history`: başarısız migration yok, uygulanmış sürümler release ile uyumlu; checksum hatasını otomatik repair ile gizleme.
- Katalog ürün/SKU/adet; müşteri/adres; aktif sepet; sipariş ve satır; ödeme denemesi; rezervasyon; bekleyen outbox sayıları karşılaştırılır. Özet çıktılara kişisel veri yazılmaz.
- Sipariş para birimi, brüt/vergi/indirim/kargo toplamları ve ödeme tutarları karşılaştırılır; para hesapları NUMERIC/BigDecimal kalır.
- Backend health, kimlik doğrulama, ürün okuma ve test hesabıyla sepet/checkout akışı çalışır. DB restart sonrası aynı kayıtlar okunur.
- Restore süresi ölçülür; sorumlu kişi ve zaman kayıt edilir. Yalnız `pg_restore --list` başarısı geri yükleme kanıtı değildir.

## Geçiş ve geri dönüş

1. Release SHA, önceki çalışan sürüm, DB migration listesi ve dış servis konfigürasyon sürümlerini kaydet. Yeni eklenen şema önceki uygulamayla uyumlu mu staging'de dene.
2. Satış yazımlarını ve ilgili worker'ları kontrollü durdur; uçuşta ödeme/callback/ERP işi kalıp kalmadığını say. Bakım sayfası tek başına API/worker yazımlarını durdurmaz.
3. Son güvenli yedeği al; snapshot zamanını kaydet. Yeni uygulamayı doğrulanmış DB'ye bağla ve kapılarla sınırlı smoke test yap.
4. Yeni sipariş yazılmadan önce hata varsa eski uygulamaya dönüş, yalnız şema uyumu kanıtlıysa yapılır. Migration geri alma için tablo silme veya Flyway geçmişini değiştirme kullanılmaz.
5. Yeni sipariş/ödeme oluştuysa eski yedeği production üzerine yükleme: bu kayıtları kaybettirir. Önce yazımı durdur, etkilenen sipariş/ödeme aralığını çıkar; ileri düzeltme veya yeni kayıtları koruyan mutabakat planı uygula.
6. Worker'ları ve trafiği kontrollü aç; hatalı ödeme, stok farkı, başarısız işler, DB disk/bağlantı kullanımı ve son başarılı yedek yaşını izle.

## Özel belge depolama: yedek ve geri yükleme etkisi (7. tur, V46)

`PRIVATE_DOCUMENTS_BACKEND=s3` ile yazılan **yeni** faturalar, kargo etiketleri ve katalog dışa aktarma dosyaları artık veritabanında değil, özel S3 kovasındadır. Sonuçlar:

- `pg_dump` yedeği bu belgelerin baytlarını **içermez**; yalnız satır, `storage_backend='s3'` ve `storage_key` bulunur. DB tek başına geri yüklenirse satırlar durur ama nesne yoksa indirme 404/410 verir.
- Kova için ayrı yedek şarttır: sürümleme (versioning) açık, silme koruması/yaşam döngüsü tanımlı, mümkünse ikinci bölge/hesapta çoğaltma. Kova yedeği ile DB yedeğinin zamanı birlikte kaydedilir; restore provasında “DB'deki her `s3` satırının nesnesi var mı” sayımı yapılır.
- Fatura belgeleri yasal saklama kapsamındadır; kova yaşam döngüsü kuralı fatura öneklerini (`private/invoice/`) süresiz/yasal süre boyunca tutmalıdır. Kargo etiketi ve dışa aktarma önekleri (`private/carrier-label/`, `private/catalog-export/`) kısa ömürlüdür; uygulama bunları iptal/süre dolumunda kendisi siler.
- Kovanın herkese açık erişimi kapalı kalır; erişim anahtarı yalnız bu kovaya yetkili olmalı ve medya anahtarından ayrı tutulmalıdır.
- Geri dönüş: `PRIVATE_DOCUMENTS_BACKEND=database` yapmak yalnız yeni yazımları değiştirir; `s3` satırları okunabilmek için `PRIVATE_DOCUMENTS_S3_ENABLED=true` kalmalıdır. Aktarım işi (backfill) DB baytlarını yalnız doğrulamadan sonra NULL'lar, bu yüzden aktarımdan **önce** alınan DB yedeği hâlâ baytları taşır; aktarım bitince bu yedeklerin saklama süresi belgelenmelidir.
- Bu teslimde gerçek bir S3/MinIO sunucusuna karşı koşu yapılmadı (ortamda Docker ve ağ yok); testler süreç içi S3 ikizi kullanır. İlk gerçek kovada dry-run + küçük `MAX_ROWS` ile denenmelidir.

## Staging ve sürüm operasyonu (8. tur: betikler ve kontrol listesi)

Bu bölüm yalnız betik ve prosedür tanımlar; bulutta staging ortamı **kurulmuş değildir** (kurmak ayrı yetki ister). Betikler `scripts/release/` altındadır, CI'da `release-scripts` işi `shellcheck` 0.10.0 ile temizliğini doğrular.

### Staging kontrol listesi

- **Ayrı veritabanı:** production DB'ye hiçbir koşulda bağlanmaz; staging Postgres örneği ayrı sunucu/hizmettir. Veri production yedeğinden gelecekse önce kişisel veri kararı verilir (maskeleme ya da yalnız yetkili ekipte kısa ömürlü kullanım); staging yedeği production yedeğiyle aynı saklama süresine tabi tutulur.
- **Ayrı kovalar:** `PRIVATE_DOCUMENTS_S3_BUCKET` ve medya kovası staging'e özel, ayrı erişim anahtarlı olur. Production kovasının anahtarı staging'de bulunmaz; `PRIVATE_DOCUMENTS_SWEEPER_ENABLED` staging'de **kapalı** kalır (yanlış kovaya yönelirse silme riski).
- **Aynı imaj:** staging'de çalışan imaj, production'a gidecek imajla aynı derleme çıktısıdır (aynı SHA / aynı imaj özeti); production için yeniden derleme yapılmaz.
- **Ortam farkı:** her yayından önce iki ortamın değişken **adları** karşılaştırılır (değerler yazdırılmaz): eksik/fazla ad, bayrak (`*_ENABLED`, `*_PROVIDER`, `PAYMENT_PROVIDER`, `CSP_MODE`) farkı listelenir ve her fark gerekçelendirilir. Staging'de gerçek ödeme, kargo, e-fatura ve e-posta sağlayıcısı **kapalı ya da sandbox** olur; gerçek müşteriye e-posta gitmez.
- **Erişim:** staging adresleri herkese açık dizinlenmez (`robots` engeli ya da erişim koruması); test hesabı parolaları depoya yazılmaz.

### Yayın adımları

1. Yayın SHA'sını ve imajı kaydet; `docs/gpt-5.6/ILERLEME.md` ve açık PR durumunu kontrol et.
2. Migration provası, production'dan **yeni alınmış** yedekle, yerel/özel bir Postgres'te:
   `PGHOST=127.0.0.1 PGPORT=5432 PGUSER=postgres scripts/release/migration-dry-run.sh /yol/yedek.dump services/commerce-api/target/commerce-api-0.0.1-SNAPSHOT.jar`.
   Betik yalnız `migration_dryrun_*` adlı geçici bir veritabanı açar ve siler, uygulamanın kendi Flyway göçlerini çalıştırır (uygulamayı başlatmaz), anahtar tabloların önceki/sonraki **satır sayısını** yazar (içerik yok). Çıkış kodu 0 değilse veya bir tabloda satır azaldıysa yayın durur. Süreyi not et: production göçü de buna yakın sürer. Uzak `PGHOST` ancak `ALLOW_REMOTE_HOST=1` ile ve yalnız özel prova sunucusunda kullanılır.
3. Staging'e aynı imajı dağıt, ardından duman testi:
   `STOREFRONT_URL=... ADMIN_URL=... API_URL=... scripts/release/smoke.sh`. Sağlık uçları, ana sayfa/kategori/ürün sayfaları (CSP ve güvenlik başlıkları), genel katalog API'si ve yönetim giriş sayfası denenir; kimlik bilgisi gerekmez, çıktıya gövde ya da başlık değeri yazılmaz. Bir kontrol başarısızsa çıkış kodu 1'dir.
4. Production için 'Geçiş ve geri dönüş' bölümündeki adımlar (yazımı durdur, yedek, dağıt) uygulanır; dağıtımdan sonra aynı `smoke.sh` production adreslerine karşı koşulur. `smoke.sh` salt okunurdur ve test siparişi oluşturmaz; sepet/ödeme akışı için ayrıca elle kabul yapılır.
5. İlk 30 dakika: `/sistem-durumu`, 5xx oranı ve DEAD kuyruk alarmları izlenir.

### Geri alma ölçütleri

Aşağıdakilerden biri olursa önce yazım durdurulur, sonra karar verilir:

- Duman testi dağıtımdan sonraki 10 dakika içinde geçmiyorsa (sağlık ucu, katalog API'si veya CSP başlığı yok).
- 5 dakikalık pencerede 5xx oranı alarm eşiğini aşıyor ya da ödeme/sipariş akışında yeni DEAD kayıtlar oluşuyorsa.
- Göç hata verdiyse ya da prova sayımlarında satır azalması görüldüyse (dağıtım hiç başlatılmaz).
- Geri alma yalnız şema önceki uygulamayla uyumluysa önceki imaja dönmektir. Yeni sipariş/ödeme oluştuysa yedeği üzerine yükleme; 'Geçiş ve geri dönüş' 5. adımındaki ileri düzeltme planı uygulanır. Flyway göçü geri alınmaz, geçmiş tablosu elle değiştirilmez.

### Sahipsiz özel belge taraması

`PRIVATE_DOCUMENTS_SWEEPER_ENABLED=true` (varsayılan kapalı) ve `S3_ENABLED=true` ile periyodik iş kovayı sayfa sayfa listeler; hiçbir satırın başvurmadığı ve `GRACE_HOURS` (varsayılan 24) süresinden eski nesneleri siler. Varsayılan **dry-run**: önce `PRIVATE_DOCUMENT_ORPHAN_SWEEP` denetim kaydındaki `orphans` sayısı beklenenle karşılaştırılır, sonra `SWEEPER_DRY_RUN=false`. Koşu başına silme üst sınırı `MAX_DELETES` (1000). Kargo etiketi iptalinde nesne artık satır değişikliği commit olduktan sonra silinir; silme başarısızsa nesneyi tarama toplar. Uygulama bugün sipariş/fatura satırı silmez (KVKK silme siparişleri ve faturaları yasal saklama için korur); satırı DB'den elle ya da saklama süresi aracıyla silen biri, kovadaki nesnenin tarama ile toplanacağını bilmelidir.

## Bu teslimin kanıt sınırı

`postgres-persistence` CI işi disposable bir Compose projesinde örnek kayıt/tutarla container replacement + pg_dump/pg_restore denemesi yapar. Mevcut API testleri boş test DB'sinde Flyway ve uygulama bütünlüğünü doğrular. **Bunlar gerçek production veri restore'u, gerçek sağlayıcı disk dayanıklılığı veya Netsis/ödeme kabulünün yerine geçmez.** Bu üç kanıt alınmadan “canlı veritabanı hazır, sorun olmaz” denmez.


## 28 Eylül 2026 — main birleştirmesi sırasında yayın duraklatma

Kullanıcı PR #34 içindeki tamamlanan işleri main’e alma yetkisi verdi; canlıyı kapalı tutma talimatı sürüyor. `29harf-b2c-test` Railway production ortamında main kaynak bağlantıları korundu; storefront, admin ve commerce-api watchPatterns ayarları `/__manual_release_only__/**` yapıldı ve tekrar okunarak doğrulandı. Repo bu yolda dosya içermez. Bu, main push değişikliklerinin otomatik uygulama deployment’ı tetiklemesini önler; deployment/redeploy veya staged changes kabulü yapılmadı. Mevcut bakım bayrakları ve DB/volume ayarları değiştirilmedi.

Yayın ancak ayrıca yetkilendirildiğinde, önce bu rehberdeki staging/yedek/kabul kapıları tamamlanmalı; ardından önceki watchPatterns geri yüklenebilir:

| Servis | Önceki watchPatterns |
|---|---|
| storefront | `/apps/storefront/**`, `/packages/ui/**` |
| admin | `/apps/admin/**` |
| commerce-api | `/services/commerce-api/**` |

Bu tablo mevcut eski ayarların kaydıdır. Admin ortak UI paketini de kullandığından yayını yeniden açarken `/packages/ui/**` izlemesi ayrıca değerlendirilmelidir. Watch patterns elle redeploy işlemini engellemez; yayın yetkisi yerine geçmez.


## Alarm kuralları ve ilk müdahale

Prometheus alarm kuralları kodla birlikte tutulur: [`infra/observability/alerts.yml`](../../infra/observability/alerts.yml). Birim testleri `alerts.test.yml`, yerel Prometheus + Alertmanager (`--profile observability`) için [rehber](../../infra/observability/README.md). CI `observability-rules` işi sabit sürümlü `promtool` ile `check rules` ve `test rules` çalıştırır.

**Bu bir canlı alarm kanıtı değildir.** Kurallar sentetik serilerle sınanır; gerçek Prometheus/Alertmanager kurulumu, bildirim alıcıları, nöbet çizelgesi ve test alarmı N21 kapsamında hâlâ eksiktir. Alertmanager yapılandırmasında gerçek alıcı yoktur.

**Eşikler yer tutucudur.** Aşağıdaki sayılar işletmeyle (sipariş hacmi, mesai/nöbet saatleri, kabul edilen gecikme) konuşulup ayarlanmadan gerçek satış açılışına taşınmaz:

| Alarm grubu | Uyarı | Kritik | `for` |
|---|---|---|---|
| 5xx oranı (istek ≥ ~6/dk iken) | > %2 | > %10 | 10 dk / 5 dk |
| HTTP p95 gecikme | > 1 sn | > 2,5 sn | 15 dk / 10 dk |
| DB havuzu | etkin/maks ≥ %90 | bekleyen bağlantı > 0 | 10 dk / 5 dk |
| JVM GC sonrası canlı veri / maks | > %85 | > %95 | 15 dk / 10 dk |
| Kuyrukta DEAD kayıt | 1–9 | ≥ 10 | 10 dk |
| Kuyruktaki en eski kayıt yaşı | > 30 dk | > 2 saat | 10 dk |
| Kuyruk derinliği (`pending`/`ready`) | > 500 | > 2000 | 15 dk |
| Belirsiz e-posta teslimatı | > 0 | — | 30 dk |
| Ödeme uzlaştırma DEAD | — | ≥ 1 | 5 dk |
| Ödeme uzlaştırma yaşı | > 30 dk | > 2 saat | 10 dk |
| Katalog senkronu başarısız (24 sa) | ≥ 1 | ≥ 5 | 15 dk |
| Son başarılı katalog senkronu | > 6 sa | > 24 sa | 10 dk |
| İncelenmemiş KRİTİK stok/fiyat uyarısı | > 0 | en eskisi > 2 sa | 15 dk |

Uygulamanın `/sistem-durumu` eşikleri (`SYSTEM_HEALTH_*`) bunlardan bağımsızdır; iki yerin tutarlı kalması operasyonun sorumluluğundadır. Gauge'lar `GET /actuator/prometheus` (Bearer `METRICS_TOKEN`) üzerinden `commerce_system_backlog{check,metric}` ve `commerce_system_health_status{check}` olarak okunur. `order_export`, `invoice_documents` ve `carrier_shipments` için `metric="connected"` 0 ise sağlayıcı kapalıdır; bu kuyruklarda yaş ve derinlik alarmları susar (bekleme normaldir), DEAD alarmı çalışmaya devam eder.

Önem düzeyi: `critical` ilgili kişiyi mesai dışında da uyandırmalıdır (işletme karar verir); `warning` mesai içinde bilet/kanal mesajıdır. Aşağıdaki "kim" sütunu önerilen ilk sahiptir, gerçek nöbet atamaları işletmeye aittir.

Genel ilk adım: admin panelde `/sistem-durumu` ilgili kartı açın (kart, uyarıyı üreten sayıları ve ilgili ekrana bağlantıyı gösterir); aynı anda birden çok kuyruk kırmızıysa önce `CommerceApiMetricsDown` ve veritabanı alarmlarına bakın, çünkü kök neden genellikle oradadır.

<a id="alarm-commerceapimetricsdown"></a>
### CommerceApiMetricsDown (kritik)

- **Anlamı:** Prometheus 5 dakikadır `commerce-api` metriklerini okuyamıyor. Uygulama çökmüş, yeniden başlıyor, `METRICS_TOKEN` değişmiş ya da ağ yolu kopmuş olabilir. Bu sırada diğer alarmlar kördür.
- **İlk kontroller:** `GET /actuator/health/readiness` yanıtı; barındırma sağlayıcısında son dağıtım/yeniden başlatma; uygulama logunda (`requestId` korelasyonlu) başlangıç hatası; Prometheus tarafında hedef sayfasındaki hata metni (401 = token, 404 = `METRICS_TOKEN` boş, bağlantı hatası = ağ).
- **Kim:** Geliştirici / altyapı nöbetçisi. Mağaza da kapalıysa işletme yöneticisi bilgilendirilir.

<a id="alarm-commercehealthgaugesunreadable"></a>
### CommerceHealthGaugesUnreadable (uyarı)

- **Anlamı:** Sistem durumu sorgusu hata veriyor (gauge'lar `NaN`); çoğunlukla veritabanına ulaşılamıyor ya da sorgu zaman aşımına uğruyor. Kuyruk alarmları bu sırada güvenilmezdir.
- **İlk kontroller:** `/sistem-durumu` sayfası açılıyor mu; DB bağlantı havuzu alarmları (`CommerceDbPool*`); veritabanı sağlayıcısı durumu ve bağlantı limiti; uygulama logunda `SystemHealthService` hataları.
- **Kim:** Geliştirici / veritabanı sorumlusu.

<a id="alarm-commercehttp5xxratehigh"></a>
### CommerceHttp5xxRateHigh (uyarı / kritik)

- **Anlamı:** Sağlık probu dışındaki isteklerin yüzde 2'den (kritik: yüzde 10) fazlası 5xx ile bitiyor. Müşteri sepet/ödeme/katalog işlemlerinde hata görüyor olabilir.
- **İlk kontroller:** Hangi `uri` ve `status`'un arttığını Prometheus'ta `sum by (uri, status) (rate(http_server_requests_seconds_count{status=~"5.."}[5m]))` ile bulun; aynı anda DB havuzu, JVM yığını ve dış sağlayıcı (ödeme, Elasticsearch) alarmlarına bakın; logda `requestId` ile hatalı isteği izleyin; son dağıtım varsa geri alma değerlendirilir.
- **Kim:** Geliştirici nöbetçisi; ödeme ucundaysa işletme yöneticisi de bilgilendirilir.

<a id="alarm-commercehttplatencyhigh"></a>
### CommerceHttpLatencyHigh (uyarı / kritik)

- **Anlamı:** Son 5 dakikada p95 yanıt süresi 1 sn'yi (kritik: 2,5 sn) aştı. Kovalar 0,1/0,25/0,5/1/2,5/5 sn'dir; değer kova içinde doğrusal yaklaşıktır.
- **İlk kontroller:** En yavaş `uri`'ler (`histogram_quantile` değerini `uri` kırılımıyla çalıştırın); DB havuzu ve yavaş sorgular; Elasticsearch/Redis/ödeme sağlayıcısı yanıt süreleri; yoğun bir toplu işlem (katalog senkronu, rapor dışa aktarma) çalışıyor mu.
- **Kim:** Geliştirici.

<a id="alarm-commercedbpoolsaturated"></a>
### CommerceDbPoolSaturated (uyarı)

- **Anlamı:** HikariCP etkin bağlantıları havuz üst sınırının yüzde 90'ında ve üstünde (10 dk). Yük artışı, yavaş sorgu ya da sızan bağlantı belirtisi.
- **İlk kontroller:** PostgreSQL'de uzun süren sorgular ve kilit bekleyenler; son dağıtım; havuz boyutu ile veritabanı bağlantı limiti uyumu; aynı anda 5xx/gecikme alarmı var mı.
- **Kim:** Geliştirici / veritabanı sorumlusu.

<a id="alarm-commercedbpoolexhausted"></a>
### CommerceDbPoolExhausted (kritik)

- **Anlamı:** Havuz tükendi; istekler bağlantı bekliyor (`hikaricp_connections_pending > 0`, 5 dk). Zaman aşımı ve 5xx beklenir.
- **İlk kontroller:** Önceki alarmla aynı; ek olarak takılı transaction (`idle in transaction`) ve kilit zincirleri. Geçici hafifletme olarak uygulamanın yeniden başlatılması yalnız kök neden kaydedildikten sonra düşünülür. Veriyi silen/ezen komut çalıştırılmaz.
- **Kim:** Geliştirici nöbetçisi + veritabanı sorumlusu.

<a id="alarm-commercejvmheaphigh"></a>
### CommerceJvmHeapHigh (uyarı / kritik)

- **Anlamı:** GC sonrası canlı veri, en yüksek yığının yüzde 85'ini (kritik: yüzde 95) aştı. Bellek sızıntısı ya da yetersiz bellek ayarı; sonunda `OutOfMemoryError` ve yeniden başlatma gelir. Seri ilk büyük GC'den sonra oluştuğundan yeni başlayan uygulamada alarm sessizdir.
- **İlk kontroller:** Artış trendi (sürekli mi, dağıtımla mı başladı); büyük rapor/dışa aktarma işlemleri; kapsayıcı bellek sınırı ile `-Xmx`/`MaxRAMPercentage` uyumu.
- **Kim:** Geliştirici.

<a id="alarm-queueitemsdead"></a>
### QueueItemsDead (uyarı: 1–9 / kritik: ≥ 10)

- **Anlamı:** `check` etiketindeki kuyrukta otomatik yeniden denemeleri tükenmiş (DEAD) ya da sağlayıcının kalıcı reddettiği kayıt var. Kontroller: `order_export` (ERP aktarımı), `invoice_documents` (fatura; reddedilenler dahil), `carrier_shipments` (kargo), `notification_outbox` (e-posta), `durable_jobs`, `search_outbox`, `stock_alert_events`, `price_alert_events`.
- **İlk kontroller:** `/sistem-durumu` kartındaki "son hata" metni (kişisel veri içermez) ve ilgili ekran: ERP için `/erp-aktarim`, fatura için `/faturalar`, kargo için `/depo`, e-posta için `/bildirimler`. Aynı hata birçok kayıtta tekrarlanıyorsa sağlayıcı ayarı/kimlik bilgisi ya da veri eşlemesi sorunudur; tek tek yeniden kuyruğa almadan önce nedeni düzeltin. Yeniden kuyruğa alma ADMIN yetkisiyle ve denetim kaydıyla yapılır; ERP/fatura/kargo kayıtlarında sağlayıcıda zaten oluşmuş bir kayıt olup olmadığı önce doğrulanır (çift sipariş/fatura/gönderi riski).
- **Kim:** ERP/fatura/kargo için işletme operasyonu + ADMIN; e-posta için destek (SUPPORT) ve ADMIN; teknik kuyruklar için geliştirici.

<a id="alarm-queueoldestitemstale"></a>
### QueueOldestItemStale (uyarı / kritik)

- **Anlamı:** Kuyruktaki en eski, işlenmeye hazır kayıt 30 dakikadan (kritik: 2 saat) uzun süredir bekliyor. İşçi çalışmıyor, kilitlenmiş ya da sağlayıcı yanıt vermiyor. `connected=0` olan (sağlayıcısı kapalı) kuyruklar için bu alarm üretilmez.
- **İlk kontroller:** İlgili işçi bayrağı açık mı (`NOTIFICATION_WORKER_ENABLED`, `CATALOG_SYNC_WORKER_ENABLED`, `SEARCH_INDEX_WORKER_ENABLED`, `STOCK_ALERT_WORKER_ENABLED`, `ORDER_EXPORT_WORKER_ENABLED` ve sağlayıcı seçimleri `ORDER_EXPORT_PROVIDER`/`INVOICE_PROVIDER`/`CARRIER_PROVIDER`); uygulama logunda işçi hataları; sağlayıcı durum sayfası; `RUNNING` durumda kalan kayıtlar (kilit süresi dolunca yeniden alınır). Beklenmedik biçimde `connected=0` görünüyorsa sağlayıcı yapılandırması eksiktir.
- **Kim:** Geliştirici; sağlayıcı kaynaklıysa işletme operasyonu.

<a id="alarm-queuedepthhigh"></a>
### QueueDepthHigh (uyarı / kritik)

- **Anlamı:** Kuyrukta işlenmeyi bekleyen kayıt sayısı 500'ü (kritik: 2000) aştı ve 15 dakikadır yüksek. İşleme hızı gelen işten düşük ya da işçi yavaş.
- **İlk kontroller:** Birikimin kaynağı (kampanya, toplu katalog güncellemesi, yoğun sipariş); `oldest` yaşı da artıyor mu (artıyorsa işçi duruyor, sabitse yalnız yoğunluk); sağlayıcı hız sınırları. Eşikler gerçek sipariş hacmine göre ayarlanmalıdır.
- **Kim:** Geliştirici; ERP/kargo ise işletme operasyonu.

<a id="alarm-notificationdeliveryunknown"></a>
### NotificationDeliveryUnknown (uyarı)

- **Anlamı:** E-posta sağlayıcısına gönderilmiş ama sonucu bilinmeyen (`UNKNOWN_DELIVERY`) bildirimler var. Çift e-posta riski nedeniyle otomatik yeniden gönderilmezler; bir operatör karar vermelidir.
- **İlk kontroller:** `/bildirimler` ekranında belirsiz kayıtlar. Sağlayıcı panelinde gönderim kaydı varsa "Gönderildi say", yoksa "Yeniden gönder" seçilir (ikisi de denetim kaydı bırakır). Çok sayıda kayıt aynı anda belirsizleştiyse sağlayıcı kesintisi/SMTP zaman aşımı olabilir.
- **Kim:** Destek (SUPPORT) / ADMIN.

<a id="alarm-paymentreconciliationdead"></a>
### PaymentReconciliationDead (kritik)

- **Anlamı:** Ödeme uzlaştırma işi başarısız (DEAD): tahsilat ile sipariş durumu arasındaki fark (geç/yinelenen callback, tutar-para birimi uyuşmazlığı) otomatik çözülemedi. Müşteriden para alınmış ama sipariş ödenmemiş görünüyor olabilir (veya tersi).
- **İlk kontroller:** `/odeme-uzlastirma` ekranında ilgili kayıt ve sipariş; ödeme sağlayıcısı panelinden gerçek tahsilat durumu; tutar ve para birimi. Sipariş durumunu elle değiştirmeden önce sağlayıcı kaydı doğrulanır; gerekirse iade süreci başlatılır (`/iadeler`, onay eşiği geçerlidir). Ödeme veya iade işlemleri idempotent anahtarla yürür; aynı işlemi elle tekrar göndermeyin.
- **Kim:** İşletme yöneticisi (MANAGEMENT) / ADMIN; destek müşteriyi bilgilendirir.

<a id="alarm-paymentreconciliationstale"></a>
### PaymentReconciliationStale (uyarı / kritik)

- **Anlamı:** Açık ödeme uzlaştırma kayıtlarının en eskisi 30 dakikadan (kritik: 2 saat) uzun süredir çözülmedi.
- **İlk kontroller:** `/odeme-uzlastirma` ekranı; uzlaştırma işçisi çalışıyor mu ve sağlayıcıya ulaşabiliyor mu; webhook teslimleri (imza/sır hatası) ve sağlayıcıdan gelen gecikmeler.
- **Kim:** Destek (SUPPORT) / MANAGEMENT; işçi sorunuysa geliştirici.

<a id="alarm-refundneedsattention"></a>
### RefundNeedsAttention (kritik)

- **Anlamı:** Para iadesi sağlayıcıdan net sonuç alamadı ve elle inceleme bekliyor (`needs_attention`). Yeniden göndermek çift iade riski taşır.
- **İlk kontroller:** `/iadeler` ilgili iade; ödeme sağlayıcısı panelinde iade kaydı var mı. Varsa sonuç elle işlenir, yoksa yetkili kişi yeniden deneme kararı verir. İade tutarı sunucuda sipariş satır anlık görüntüsünden hesaplanır; istemci değerine güvenilmez.
- **Kim:** MANAGEMENT / ADMIN.

<a id="alarm-reservationexpiryoverdue"></a>
### ReservationExpiryOverdue (uyarı)

- **Anlamı:** Ödemesi gelmemiş siparişlerin stok rezervasyon süresi dolduğu halde sipariş kapanmadı; stok boşuna ayrılı kalıyor.
- **İlk kontroller:** `ORDER_RESERVATION_EXPIRY_WORKER_ENABLED` (varsayılan açık) ve işçi logları; `/sistem-durumu` "Süresi geçen rezervasyonlar" kartı.
- **Kim:** Geliştirici.

<a id="alarm-catalogsyncfailing"></a>
### CatalogSyncFailing (uyarı / kritik)

- **Anlamı:** Son 24 saatte katalog senkronu 1 (kritik: 5) veya daha fazla kez başarısız oldu. Fiyat ve stok verisi eskiyor olabilir.
- **İlk kontroller:** `/sistem-durumu` katalog kartı ve son çalışma hata özeti; Netsis/ERP erişilebilirliği, kimlik bilgisi süresi, beklenmedik veri biçimi. Gerçek Netsis bağlantısı henüz kurulmadıysa sürücü `disabled`'dır ve bu alarm üretilmez. Netsis veritabanına doğrudan müdahale edilmez; yalnız desteklenen uygulama katmanı kullanılır.
- **Kim:** Geliştirici + ERP sorumlusu.

<a id="alarm-catalogsyncstuck"></a>
### CatalogSyncStuck (uyarı)

- **Anlamı:** Bir katalog senkronu bir saatten uzun süredir `RUNNING` durumda; takılmış olabilir (kilit veya zaman aşımı).
- **İlk kontroller:** Uygulama logunda senkron çalışması; işlemin gerçekten sürüp sürmediği; kilit süresi (`CATALOG_SYNC_LOCK_TIMEOUT_SECONDS`) sonrasında yeni çalışma başlıyor mu.
- **Kim:** Geliştirici.

<a id="alarm-catalogsyncstale"></a>
### CatalogSyncStale (uyarı / kritik)

- **Anlamı:** Son başarılı senkrondan 6 saat (kritik: 24 saat) geçti. Mağaza eski fiyat/stok gösteriyor olabilir. Alarm yalnız senkron işçisi açıkken ve `/sistem-durumu` katalog kartı uyarı/kritikken çalışır.
- **İlk kontroller:** Önceki iki katalog alarmı; işçi bayrağı ve zamanlama; ERP tarafında planlı bakım. Süre kritikse satışa açık ürünlerin fiyat/stok güvenilirliği için işletme bilgilendirilir.
- **Kim:** Geliştirici + ERP sorumlusu; MANAGEMENT bilgilendirilir.

<a id="alarm-catalogcriticalanomalyunreviewed"></a>
### CatalogCriticalAnomalyUnreviewed (uyarı / kritik)

- **Anlamı:** İncelenmemiş KRİTİK stok/fiyat uyarısı var (ör. fiyatın 0'a çekilmesi, stoğun sıfırlanması, açık siparişi olan SKU'nun pasifleştirilmesi). Kayıt değişikliği engellemez; hatalı veri mağazaya yansımış olabilir. 15 dakikada uyarı, en eskisi 2 saati aşınca kritik.
- **İlk kontroller:** `/veri-uyarilari` ekranında kritik kayıtlar (kaynak: ERP senkronu mu panel düzenlemesi mi). Değişiklik hataysa ürün düzeltilir/yayından alınır; meşru ise "İncelendi" işaretlenir (denetimli). Sıfır fiyatlı ürün satışa açıksa önce yayından alın.
- **Kim:** Depo (WAREHOUSE) / MANAGEMENT / ADMIN.
