> ARŞİV — 25 Eylül 2026 teknoloji kararıyla yürürlükten kalktı. Uygulama talimatı olarak izlemeyin. Güncel giriş: [yeni rehber](../../README.md).

# 29 Harf B2C uygulama rehberi

Bu belge, mevcut Laravel/Livewire kod tabanını **29 Harf'in kendi tek satıcılı B2C e-ticaret platformuna** dönüştürmek için ana uygulama sözleşmesidir.

## Ürün hedefi

- Satıcı: yalnız **29 Harf**.
- Müşteri: normal bireysel/perakende müşteri.
- Personel: 29 Harf'in eklediği yönetim/depo/destek/içerik kullanıcıları; ayrı satıcı değildir.
- B2B: bu uygulamanın kapsamı dışındadır ve değiştirilmez.
- Ortak operasyonel kaynak: Logo Netsis.
- Başlangıç katalog büyüklüğü: yaklaşık 1.000 ürün; veri modeli ve sorgular on binlerce ürüne büyümeyi engellemeyecek şekilde tasarlanır.
- Para birimi: TRY.
- Amaç: Trendyol/Hepsiburada benzeri hızlı katalog, arama, ürün detayı, sepet, checkout, ödeme, kargo, iade ve hesap deneyimi; çok satıcılı marketplace mimarisi değil.

## Bugünkü repository durumu — 24 Eylül 2026

İncelenen `main` commit'i: `b59b62dbe970f266e7317d80aa0c4664325df2b7`.

Mevcut stack:
- PHP 8.3
- Laravel 13.x
- Livewire 4.x
- Vite + Tailwind 4
- varsayılan geliştirme veritabanı SQLite

Mevcut uygulama B2B kökenlidir:
- cari kodu ile giriş zorunlu,
- vitrin rotalarının tamamı `auth` arkasında,
- `products` tablosunda `fiyat1..fiyat5`, cari/toptan odaklı ürün alanları bulunuyor,
- sepet yalnız giriş yapmış kullanıcıya bağlı,
- sipariş modeli ödeme, sevkiyat ve iade durumlarını ayırmıyor,
- Logo Netsis entegrasyon adapter'ı bulunmuyor.

Bu nedenle eski `products` tablosunu doğrudan halka açmak güvenli B2C başlangıcı değildir.

## Hedef mimari

```text
Müşteri tarayıcısı
       |
Laravel + Livewire B2C uygulaması
       |
       +-- Storefront Catalog (yerel B2C projection)
       +-- Search / Filter
       +-- Cart / Checkout
       +-- Orders / Payments
       +-- Shipping / Returns
       +-- Customer Account
       +-- Admin / Operations
       |
       +-- Queue / Outbox
       |
       +----> Logo Netsis REST / NetOpenX
       +----> Ödeme sağlayıcısı
       +----> Kargo sağlayıcısı
       +----> E-posta servisi
       +----> Object Storage / CDN
```

### Neden yerel storefront katalog?

Mağaza her ürün listeleme isteğinde Netsis'e bağlanmaz. Netsis ürün/fiyat/stok kaynağıdır; müşteri trafiği Laravel'in yerel B2C katalog tablosundan karşılanır.

Bunun faydaları:
- Netsis kısa süre erişilemezse vitrin tamamen çökmez.
- arama, filtre ve SEO sorguları ERP'yi yormaz.
- yalnız doğrulanmış B2C fiyatı yayımlanır.
- senkronizasyon tekrar çalıştırıldığında aynı ürün ikinci kez oluşmaz.
- ürün sayısı büyüdüğünde cache ve arama indeksine geçiş kolaylaşır.

## Veri sahipliği

| Veri | Ana kaynak | B2C davranışı |
|---|---|---|
| Stok kodu / barkod / temel ürün kimliği | Netsis | Yerel storefront projection'a senkronize edilir |
| B2C satış fiyatı | Netsis'te seçilecek gerçek perakende fiyat listesi | Yerelde cache edilir; B2B fiyatından türetilmez |
| Fiziksel stok | Netsis'te seçilecek depo/depolar | Yerelde okunur; checkout öncesi güncellik kontrol edilir |
| Ürün SEO metni / slug / merchandising | B2C uygulaması | Yerel yönetilir; Netsis güncellemesiyle silinmez |
| Görseller | B2C object storage/CDN | Netsis ürün kimliğiyle ilişkilendirilir |
| Müşteri hesabı / adres / tercih | B2C | B2B cari hesabına dönüştürülmez |
| Ödeme durumu | Ödeme sağlayıcısı + B2C | Netsis satış belgesi ancak doğrulanmış iş akışında oluşur |
| Sipariş müşteri yaşam döngüsü | B2C | Uygun aşamada idempotent biçimde Netsis'e aktarılır |

## Ölçek yaklaşımı

İlk 1.000 ürün için:
- ilişkisel veritabanı,
- doğru indeksler,
- sunucu tarafı pagination/filter,
- cache,
- queue ile senkronizasyon yeterlidir.

Büyüdükçe:
- arama relevansı/filtre gecikmesi ölçülür,
- gerekirse Laravel Scout + Meilisearch/Typesense/Algolia benzeri motor eklenir,
- görseller object storage + CDN'den servis edilir,
- Netsis sync batch/delta halinde queue worker'larda çalışır.

Ürün sayısı tek başına mikroservise geçiş gerekçesi değildir.

## Yayına açılmayacak durumlar

Aşağıdakiler tamamlanmadan gerçek satış açılmaz:
- gerçek B2C Netsis fiyat/depo eşlemesi,
- ödeme sağlayıcısında gerçek sandbox doğrulaması,
- stok yarış/idempotency testleri,
- kargo ve iade kuralları,
- müşteri sözleşme/ön bilgilendirme içeriği,
- migration/backup/rollback prosedürü,
- mobil checkout ve erişim kontrolleri,
- production secret ve log redaksiyonu.

## Doğrulama kodları

- **K**: PHP syntax, Pint/static kontrol ve ilgili PHPUnit testleri.
- **DB**: migration + veri korunumu + bütünlük/eşzamanlılık kontrolü.
- **UI**: gerçek Livewire/browser akışı, mobil ve hata durumları.
- **EXT**: gerçek dış servis sandbox/REST doğrulaması.

## Çalışma düzeni

Güncel durumun tek kaynağı `ILERLEME.md` dosyasıdır. Görev kartları `GOREVLER.md` içindedir. Dış servis hesabı eksikse yapılabilen adapter/contract/test işi tamamlanır fakat EXT gerektiren görev bitmiş sayılmaz.
