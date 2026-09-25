> ARŞİV — 25 Eylül 2026 teknoloji kararıyla yürürlükten kalktı. Uygulama talimatı olarak izlemeyin. Güncel giriş: [yeni rehber](../../README.md).

# 29 Harf B2C uygulama ilerlemesi

Güncelleme: 24 Eylül 2026.

## Durum sözlüğü

- `HAZIR`: bağımlılıkları karşılanmış, başlanabilir.
- `BEKLIYOR`: önceki görev veya dış karar eksik.
- `CALISILIYOR`: aktif uygulama paketi.
- `DIS_BAGIMLILIK`: gerçek servis/işletme bilgisi olmadan tamamlanamaz.
- `INCELEMEDE`: kod ve gerekli kontroller PR'da; henüz `main` üzerinde değil.
- `TAMAMLANDI`: gerekli kod/kanıt temel dalda mevcut.

## Sabit kapsam

- Uygulama: tek satıcılı 29 Harf B2C.
- B2B uygulaması: kapsam dışı, değiştirilmez.
- ERP: Logo Netsis.
- B2C katalog: Netsis'ten senkronize edilen ayrı storefront projection.
- Başlangıç: yaklaşık 1.000 ürün; büyümeye uygun indeks/pagination/queue.

## Güncel çalışma

Çalışma dalı: `gpt-5-6/b2c-foundation`
Base commit: `b59b62dbe970f266e7317d80aa0c4664325df2b7`

**T00 INCELEMEDE:** B2C sınırı, storefront projection, Netsis adapter contract'ı, idempotent sync motoru ve CI hazır. PR #1 final kod snapshot'ında CI run #4 başarılıdır.

**T01 DIS_BAGIMLILIK:** Genel sync motoru hazır; gerçek Netsis REST/NetOpenX adapter'ının EXT kabulü için Netsis sürümü, erişim URL'si, firma/şube/depo ve B2C fiyat listesi bilgileri gerekir.

## Görev tablosu

| ID | Öncelik | Görev | Bağımlılık | Durum | Ana engel / kanıt |
|---|---|---|---|---|---|
| T00 | P0 | B2C temel sınırı ve storefront projection | — | INCELEMEDE | PR #1; migration+seed, PHPUnit ve Vite build CI run #4'te başarılı |
| T01 | P0 | Gerçek Netsis ürün/fiyat/stok okuma adapter'ı | T00 | DIS_BAGIMLILIK | Sync/upsert çekirdeği hazır; gerçek Netsis sürümü, REST endpoint, firma/şube/depo ve B2C fiyat listesi gerekli |
| T02 | P0 | Kategori/marka/özellik/varyant/görsel modeli | T00, T01 | BEKLIYOR | Gerçek veri örneği ve ürün eşlemesi |
| T03 | P0 | Herkese açık B2C vitrin ve ürün detay | T02 | BEKLIYOR | B2C fiyatı güvenli projection'dan gelmeli |
| T04 | P0 | Arama, filtre, sıralama ve pagination | T02, T03 | BEKLIYOR | İndeks ve gerçek katalog senaryosu |
| T05 | P0 | B2C kayıt/giriş/adres | T00 | BEKLIYOR | E-posta doğrulama politikası |
| T06 | P0 | Para, KDV ve fiyat hesaplama sözleşmesi | T01 | BEKLIYOR | Perakende fiyatın KDV dahil/haric tanımı doğrulanmalı |
| T07 | P0 | Misafir + kullanıcı sepeti | T03, T05, T06 | BEKLIYOR | Sunucu fiyat/stok teklifi |
| T08 | P0 | Checkout, kargo, fatura adresi ve koşullar | T07 | BEKLIYOR | Kargo tarifesi ve hukuki içerikler |
| T09 | P0 | Ödeme/stok rezervasyon çekirdeği | T06, T07 | BEKLIYOR | Idempotency ve rezervasyon modeli |
| T10 | P0 | Gerçek ödeme sağlayıcısı | T08, T09 | BEKLIYOR | Sağlayıcı + sandbox hesabı |
| T11 | P0 | Sipariş yaşam döngüsü | T09, T10 | BEKLIYOR | Ödeme/sevkiyat/iade durum ayrımı |
| T12 | P0 | Siparişi Netsis'e güvenli aktarma | T01, T11 | BEKLIYOR | Netsis belge tipi ve gerçek test ortamı |
| T13 | P0 | Kargo ve müşteri takip | T11 | BEKLIYOR | Taşıyıcı/operasyon kararı |
| T14 | P0 | İade ve refund | T10, T13 | BEKLIYOR | İade/refund operasyon kuralı |
| T15 | P0 | Bildirim/outbox ve müşteri e-postaları | T05, T11 | BEKLIYOR | Gerçek e-posta servisi/test alıcısı |
| T16 | P0 | Admin katalog/sipariş/iade operasyonu | T02, T11, T14 | BEKLIYOR | Rol matrisi |
| T17 | P0 | SEO, performans, güvenlik ve gözlemlenebilirlik | T03-T16 | BEKLIYOR | Gerçek staging/load kanıtı |
| T18 | P0 | Satış açılışı kabul paketi | T00-T17 | BEKLIYOR | Tüm P0 kanıtları |
| T19 | P1 | Trendyol/Hepsiburada kanal entegrasyonları | T18 | BEKLIYOR | Kanal hesapları/API kararları |

## Son görev kayıtları

```text
Görev: T00
Durum: INCELEMEDE
Base commit: b59b62dbe970f266e7317d80aa0c4664325df2b7
Değişiklik commit / PR: gpt-5-6/b2c-foundation / PR #1
Karşılanan kabul ölçütleri: Eski B2B products tablosuna dokunmadan storefront_products projection'ı kuruldu; public/sellable scope'ları test edildi; Netsis kapalıyken adapter sahte başarı vermiyor; idempotent katalog sync motoru aynı ürünü duplicate oluşturmadan güncelliyor ve B2C merchandising alanlarını koruyor.
Çalıştırılan kontroller: GitHub Actions CI run #4 başarılı — composer install, PHP syntax, migrate:fresh --seed, PHPUnit, frontend dependency install, Vite build.
Yapılmayan kontroller ve nedeni: Gerçek Netsis EXT testi yapılamadı; erişim/ortam bilgileri sağlanmadı.
DB/UI/EXT kanıtı: SQLite migration+seed replay ve PHPUnit başarılı; public B2C UI bu pakette bilinçli olarak açılmadı; Netsis EXT yok.
Migration / rollback etkisi: Yalnız yeni storefront_products tablosu eklenir; down migration tabloyu kaldırır; mevcut products tablosu değişmez.
Kalan dış bağımlılık: Netsis sürümü, base URL/auth, firma, şube, depo ve B2C fiyat listesi.
Sıradaki hazır görev: T01'in gerçek adapter bölümü dış bilgi bekliyor; bilgi geldiğinde full+delta Netsis sync tamamlanacak.
```

## Beklenen işletme/Netsis bilgileri

Bunlar yokken değer uydurulmaz:

- Logo Netsis ürün/sürüm bilgisi
- Netsis REST API / NetOpenX erişim yöntemi
- firma kodu
- şube kodu
- B2C stok için kullanılacak depo/depolar
- B2C satış fiyatı için kullanılacak gerçek fiyat listesi / fiyat alanı
- ürün değişiklik tarihi/version alanı
- sipariş aktarımında kullanılacak belge/sipariş tipi
- ödeme sağlayıcısı
- kargo tarifesi
- fatura/e-arşiv operasyonu

## Her görev sonrası kayıt

```text
Görev: Txx
Durum:
Base commit:
Değişiklik commit / PR:
Karşılanan kabul ölçütleri:
Çalıştırılan kontroller:
Yapılmayan kontroller ve nedeni:
DB/UI/EXT kanıtı:
Migration / rollback etkisi:
Kalan dış bağımlılık:
Sıradaki hazır görev:
```
