# 29 Harf Avm B2B

> **B2C dönüşüm çalışması:** Bu repository, ayrı yaşayan mevcut B2B sistemine dokunmadan 29 Harf'in tek satıcılı B2C mağazasına dönüştürülmektedir. Yeni geliştirmede B2B fiyat/cari akışları halka açılmaz; ortak operasyon kaynağı Logo Netsis'tir. Güncel uygulama planı için [docs/gpt-5.6/README.md](docs/gpt-5.6/README.md) dosyasından başlayın.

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
