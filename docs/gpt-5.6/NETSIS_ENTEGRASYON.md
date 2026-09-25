# Logo Netsis entegrasyon sözleşmesi

Bu belge B2C uygulaması ile Logo Netsis arasındaki sınırı tanımlar.

## Temel kural

Netsis ERP ana operasyon kaynağıdır; Java/Spring Boot ticaret motoru, React/Next.js müşteri arayüzüdür. Bu sözleşme 25 Eylül 2026 yeni mimarisine göre güncellenmiştir.

Ürün/fiyat/stok: Netsis → Java sync worker → PostgreSQL B2C katalog → Spring Boot API → Next.js mağaza.

Sipariş: Spring Boot doğrulanmış sipariş → PostgreSQL outbox → Netsis adapter'ı → Netsis belgesi.

Mağaza listeleme/detay sayfası her HTTP isteğinde Netsis'e sorgu atmaz.

## Entegrasyon kanalı

Öncelik:
1. Kullanılan Netsis sürümünün desteklediği REST API
2. Gerekiyorsa NetOpenX üzerinden kontrollü adapter

ERP veritabanına doğrudan yazma yapılmaz. Okuma için bile doğrudan tablo bağımlılığı ancak işletmenin mevcut entegrasyon mimarisi zorunlu kılıyorsa ayrıca değerlendirilir; sipariş/stok hareketi yazımı Netsis iş kurallarını atlamamalıdır.

## Konfigürasyon

Repository'ye secret yazılmaz. Ortamdan sağlanacak değerler:

- `NETSIS_DRIVER`
- `NETSIS_BASE_URL`
- `NETSIS_COMPANY`
- `NETSIS_BRANCH`
- `NETSIS_WAREHOUSE`
- `NETSIS_B2C_PRICE_LIST`
- `NETSIS_USERNAME`
- `NETSIS_PASSWORD`
- timeout/retry ayarları

## Ürün senkronizasyonu

Doğal dış anahtar `erp_stock_code` / gerçek Netsis stok kodudur.

Her ürün için minimum projection:
- stok kodu
- ad
- birim
- barkod
- marka
- KDV oranı
- doğrulanmış B2C satış fiyatı
- varsa karşılaştırma/liste fiyatı
- seçilmiş depo/depolardan satışa esas stok
- aktiflik
- ERP güncelleme zamanı/version
- son başarılı sync zamanı
- checksum

Full sync ve incremental sync aynı upsert yolunu kullanmalıdır. Aynı veri tekrar geldiğinde yeni kayıt veya gereksiz yan etki oluşmamalıdır.

## B2C merchandising alanları

Aşağıdakiler Netsis'ten güncellendi diye silinmez:
- SEO slug
- zengin ürün açıklaması
- sıralı görsel galerisi
- vitrin yayın kararı
- merchandising kategori/etiketleri
- SEO başlık/açıklama

ERP temel veri, B2C ise müşteri sunumu konusunda kendi sahiplik sınırını korur.

## Fiyat

B2C fiyatı gerçek bir Netsis perakende fiyat listesi/alanına bağlanmadan üretimde yayınlanmaz.

Kurallar:
- B2B fiyatından otomatik B2C fiyat türetme yok.
- TRY ve KDV dahil/haric semantiği işletmeyle doğrulanır.
- Java finansal hesaplarda BigDecimal, PostgreSQL NUMERIC kullanır.
- checkout öncesi fiyat güncelliği doğrulanır.

## Stok

Stok kaynağı için gerçek depo/depo kümesi tanımlanır. Bütün Netsis depolarını otomatik toplayıp satışa açma yok.

Yerel stok cache'i hızlı vitrin için kullanılır. Checkout/rezervasyon politikası stok verisinin yaşını dikkate alır.

## Arıza modu

Netsis geçici erişilemiyorsa:
- mevcut storefront katalog silinmez,
- sync hata olarak kaydedilir,
- vitrin son başarılı veriyle görüntülenebilir,
- stok/fiyat verisi kabul edilen eşiği aşacak kadar eskiyse checkout güvenli biçimde durdurulabilir,
- kullanıcıya sahte güncel stok/başarılı ERP aktarımı gösterilmez.

## Sipariş ihracı

Siparişin Netsis'e aktarılması queue + outbox üzerinden yapılır.

Her export:
- sabit bir idempotency/business key kullanır,
- aynı B2C siparişini ikinci Netsis belgesine dönüştürmez,
- Netsis belge numarası/ID'sini yerelde saklar,
- başarısızlık/retry durumunu operasyon ekranında görünür kılar.

## Gerçek entegrasyondan önce doğrulanacaklar

- Netsis tam ürün/sürüm
- REST servis sürümü ve base URL
- token/auth sözleşmesi
- firma kodu
- şube kodu
- depo/depolar
- B2C fiyat listesi/alanı
- stok ve ürün delta/version alanları
- sipariş belge tipi
- müşteri/cari açma gerekip gerekmediği
- e-fatura/e-arşiv akışının Netsis tarafındaki sahipliği
- test firma/veritabanı ve yetkili test kullanıcı hesabı

Bu bilgiler gelmeden adapter'ın gerçek başarılı olduğu iddia edilmez.

## Yeni mimaride uygulama sırası

N05 Java contract/disabled adapter/sync çekirdeği; N06 gerçek katalog EXT; N15 sipariş/fatura aktarımı. [Görev kartları](GOREVLER.md) ve [ilerleme](ILERLEME.md) aktif kaynaktır.

NetOpenX kurulumu Windows/COM gerektiriyorsa desteklenen bir Windows bridge tasarlanır; Java/Linux üzerinde yerel olarak çalışacağı varsayılmaz. Gerçek protokol/sürüm bilinmeden endpoint veya auth yöntemi uydurulmaz.

## Eşzamanlılık ve uzlaştırma

- Aynı stok koduna ait paralel sync işlemleri unique constraint ve uygun DB lock/upsert ile korunur.
- Eski kaynak versiyonu daha yeni fiyat/stok verisini ezmez.
- Tam sync tamamlanmadan eksik ürünleri topluca pasifleştirme; hata/yarım yanıtı silinme sayma.
- ERP stok güncelliği eşiği aşılırsa checkout güvenli şekilde sınırlandırılır; vitrin son bilinen veriyle kalabilir.
- Fiziksel stok, yerel rezervasyon ve dışarı aktarılmış sipariş düşümü birlikte modellenir; aynı sipariş iki kez stok düşürmez.
- Netsis idempotency desteklemiyorsa dış sipariş anahtarıyla sorgulama ve timeout uzlaştırması kurulur; kör retry ikinci belge üretmemelidir.

## N06 mevcut EXT durumu

25 Eylül 2026 kontrolünde repository yalnız boş Netsis konfigürasyon placeholder'ları içeriyor; Railway commerce-api runtime'ında `NETSIS_*` değişkeni yok. Bu nedenle N06 `DIS_BAGIMLILIK` durumundadır. Gerçek bağlantı için gereken girdiler ve kabul koşusu [N06-NETSIS-EXT-DOGRULAMA.md](N06-NETSIS-EXT-DOGRULAMA.md) içinde tutulur. Gerçek sürüm/protokol/auth bilgisi gelmeden endpoint veya adapter davranışı tahmin edilmez.
