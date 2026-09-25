> ARŞİV — 25 Eylül 2026 teknoloji kararıyla yürürlükten kalktı. Uygulama talimatı olarak izlemeyin. Güncel giriş: [yeni rehber](../../README.md).

# Logo Netsis entegrasyon sözleşmesi

Bu belge B2C uygulaması ile Logo Netsis arasındaki sınırı tanımlar.

## Temel kural

Netsis ERP sistem-of-record'dur; Laravel müşteri trafiği için e-ticaret motorudur.

```text
Netsis
  |  ürün / B2C fiyat / stok
  v
Queue tabanlı sync
  v
storefront_products + katalog tabloları
  v
Laravel storefront

Laravel doğrulanmış sipariş
  |
Outbox / idempotent export
  v
Netsis satış/sipariş belgesi
```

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
- Laravel finansal hesaplarda Decimal yaklaşımı kullanır.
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
