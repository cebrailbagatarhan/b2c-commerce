# 29 Harf AVM

**Yeni geliştirme yönü: React + TypeScript + Next.js ve Java + Spring Boot.**

25 Eylül 2026 kullanıcı kararıyla 29 Harf AVM, Trendyol/Hepsiburada benzeri tasarıma sahip kendi markalı B2C mağaza olarak yeniden kurulacaktır. Repository adı korunmuştur; aşağıdaki Laravel uygulaması mevcut/eski kod tabanıdır.

- [GPT-5.6 başlangıç rehberi](docs/gpt-5.6/README.md)
- [Yeni yol haritası ve mimari](docs/gpt-5.6/YOL_HARITASI.md)
- [N00–N23 uygulama görevleri](docs/gpt-5.6/GOREVLER.md)
- [Güncel ilerleme](docs/gpt-5.6/ILERLEME.md)

Bu değişiklik plan ve talimatları günceller; yeni uygulama kodunun tamamlandığı anlamına gelmez.

## Mevcut Laravel uygulaması — geçiş referansı

Aşağıdaki kurulum/test bilgileri eski uygulamaya aittir. `migrate:fresh --seed` mevcut veriyi siler; yalnız açıkça boş yerel/test veritabanında kullanılmalıdır. Yeni React/Java kurulum komutları N01'de eklenecektir.

Dokümantasyona göre geliştirilmiş Laravel + Livewire B2B toptan satış platformu.

## Kurulum

```bash
php artisan migrate:fresh --seed
php artisan serve
```

Tarayıcı: http://127.0.0.1:8000

## Test

```bash
php artisan serve
php tests/smoke.php
php tests/flow_check.php
```

Smoke suite covers login, all main pages, category 404, product detail, admin guard, and Alpine conflict checks.

| Rol | Cari Kodu | Şifre |
|---|---|---|
| Müşteri | `120.01.001` | `123456` |
| Admin (Netrakod) | `ADMIN` | `admin123` |

## Özellikler

- Cari kodu + şifre ile giriş
- Ürün arama, kategori, detay, favori, sepet
- Sipariş tamamlama ve sipariş geçmişi
- Cari ekstre ve ödemeler
- Kampanyalar, yeni ürünler, yeni alımlar
- Kataloglar ve kurumsal sayfalar
- Kredi kartı oranları / banka hesapları modalları
- Netrakod admin paneli (`/_netrakod`)
