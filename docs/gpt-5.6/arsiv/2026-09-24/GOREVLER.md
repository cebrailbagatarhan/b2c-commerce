> ARŞİV — 25 Eylül 2026 teknoloji kararıyla yürürlükten kalktı. Uygulama talimatı olarak izlemeyin. Güncel giriş: [yeni rehber](../../README.md).

# 29 Harf B2C görev kartları

Bu kartlar Laravel/Livewire B2C uygulamasının uygulanabilir paketleridir. Güncel durum `ILERLEME.md` içindedir.

## T00 — B2C temel sınırı ve storefront projection

**Hedef:** B2B kökenli `products` tablosunu halka açmadan, B2C için bağımsız yerel katalog temeli kurmak.

**Yapılacak:**
- B2C commerce config'i ekle.
- Netsis katalog kaynağını interface ile uygulamadan ayır.
- Sağlayıcı konfigüre değilken sahte başarı vermeyen disabled adapter kullan.
- `storefront_products` projection tablosunu ve modelini ekle.
- ERP stok kodu, B2C fiyat, KDV, stok, yayın durumu ve sync metadata alanlarını tanımla.
- B2C storefront'ta yalnız bu projection'ın kullanılacağını dokümante et.

**Kabul:** K+DB. Migration boş test DB'de çalışır; model scope testleri yayınlanmamış/inaktif ürünü public query'den çıkarır; mevcut `products` tablosu değiştirilmez.

## T01 — Gerçek Netsis okuma adapter'ı ve incremental sync

**Hedef:** Ürün/fiyat/stok verisini Netsis REST API/NetOpenX üzerinden idempotent biçimde storefront projection'a almak.

**Yapılacak:**
- gerçek endpoint/auth sözleşmesini kullanılan Netsis sürümüne göre doğrula,
- firma/şube/depo/fiyat listesi config'ini kullan,
- full ve delta sync komut/job'ları,
- stok kodunu doğal dış anahtar olarak kullan,
- checksum/version ile gereksiz update'i önle,
- retry/backoff, timeout ve redakte log,
- sync run/error kaydı,
- ürün silmek yerine inaktif/yayın dışı işaretleme.

**Kabul:** K+DB+EXT. Gerçek test Netsis ortamından örnek ürün, fiyat ve stok gelir; aynı sync iki kez duplicate oluşturmaz; hata eski kataloğu silmez.

## T02 — Katalog modeli: kategori, marka, özellik, varyant, görseller

**Hedef:** 1.000 üründen on binlere büyüyebilen temiz katalog modeli.

Kategori ağacı, marka, ürün özellikleri, varyant/SKU, barkod, çoklu/sıralı görsel, slug ve yayın hazırlığı eklenir. Netsis kimliği ile B2C merchandising verisi ayrı tutulur.

## T03 — Herkese açık vitrin ve ürün detay

Anonim müşteri B2C fiyatını görür. Auth zorunluluğu katalogdan kaldırılır ancak eski B2B fiyatları hiçbir response/HTML içine girmez. Ürün kartı, detay, stok durumu ve mobil satın alma alanı storefront projection'a bağlanır.

## T04 — Arama, filtre, sıralama ve pagination

Sunucu tarafı pagination; kategori, marka, fiyat, stok ve özellik filtreleri; kararlı sıralama. İlk sürüm SQL indeksleriyle başlar. Ölçüm gerektiğini gösterirse Laravel Scout + arama motoruna geçilir.

## T05 — B2C müşteri hesabı ve adresler

E-posta/telefon tabanlı normal tüketici hesabı, doğrulama, parola sıfırlama, adres defteri ve güvenli session. Cari kodu veya bayi onayı B2C kaydının şartı değildir.

## T06 — Para/KDV/fiyat sözleşmesi

TRY Decimal tabanlı hesap, KDV dahil perakende gösterim kuralı, indirim/net/vergi/brüt snapshot'ı. Float ile finansal karar verilmez; istemci toplamı güvenilmez.

## T07 — Misafir ve kullanıcı sepeti

Misafir sepeti, girişte deterministik merge, sunucuda güncel fiyat/stok doğrulaması, ikinci cihaz ve kullanıcı izolasyonu.

## T08 — Checkout

Teslimat/fatura adresi, kargo ücreti, net/KDV/kargo/genel toplam, koşul sürümü kabulü ve form hata durumları. Üretimde bilinmeyen kargo/koşul değerleri uydurulmaz.

## T09 — Ödeme ve stok rezervasyon çekirdeği

PaymentAttempt, stok reservation, idempotency key, tutar/TRY doğrulaması, timeout/retry/expired reservation politikası. Tarayıcı success dönüşü tahsilat kanıtı değildir.

## T10 — Gerçek ödeme sağlayıcısı

Seçilecek sağlayıcının hosted checkout/sandbox akışı, webhook imzası, replay koruması, amount/currency kontrolü ve reconciliation.

## T11 — Sipariş yaşam döngüsü

Sipariş, ödeme, hazırlama/sevkiyat ve iade durumlarını ayır. Sipariş satır ve adres snapshot'larını kalıcı tut.

## T12 — Netsis sipariş aktarımı

Ödemesi/iş kuralı tamamlanmış B2C siparişi outbox ile Netsis'e idempotent aktarılır. Netsis belge kimliği B2C siparişine yazılır. Başarısız ERP çağrısı müşteriye sahte başarı üretmez.

## T13 — Kargo/takip

Paket, taşıyıcı, takip numarası, durum geçmişi; ilk sürümde yönetici girişi yeterli olabilir. Sonradan taşıyıcı adapter'ı eklenebilir.

## T14 — İade/refund

Satır/adet bazlı iade talebi, fiziksel mal kabulü ve finansal refund ayrı olaylardır. Provider refund idempotency ve üst limit kontrolü eklenir.

## T15 — Bildirim/outbox

Kayıt doğrulama, sipariş, ödeme, kargo ve iade mesajları kalıcı outbox üzerinden; duplicate olay ikinci mesaj üretmez.

## T16 — Yönetim operasyonu

29 Harf personeli için rol bazlı ürün/merchandising, sipariş, kargo, iade, içerik ve sync hata ekranları. Personel ayrı satıcı değildir.

## T17 — SEO, performans, güvenlik, gözlemlenebilirlik

Canonical/sitemap/structured data, cache, CDN, queue monitoring, correlation ID, PII/secret redaksiyonu, rate limiting ve performans ölçümleri.

## T18 — Satış açılışı

Aynı release candidate üzerinde migration/restore, ürün sync, fiyat/stok, ödeme başarı/ret, stok yarışı, kargo, iade/refund, bildirim, mobil ve güvenlik kanıtları geçmeden canlı satış açılmaz.

## T19 — Pazaryeri kanalları (P1)

B2C çekirdeği kararlı olduktan sonra Trendyol/Hepsiburada gibi kanallar ayrı adapter olarak eklenir. Kanal ürünü/stoku B2C domain modelini kirletmez.
