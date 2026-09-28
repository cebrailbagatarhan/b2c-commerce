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
