# ADR-0001 — Yeni React/Java uygulama çalışma alanı

- Durum: Kabul edildi
- Tarih: 25 Eylül 2026
- Base: `ed606a148135554bb738df63f8e7359ebd1bb3fb`
- Görev: N00

## Bağlam

29 Harf AVM'nin yeni B2C mağazası mevcut Laravel/Livewire uygulamasını ilk aşamada silmeden, ayrı React/TypeScript/Next.js ve Java/Spring Boot çalışma alanlarında kurulacaktır. Eski uygulama geçiş tamamlanana kadar referans/demo olarak korunur ve yeni uygulamanın runtime bağımlılığı değildir.

N00 incelemesinde:
- `main` başı `ed606a148135554bb738df63f8e7359ebd1bb3fb` idi ve açık PR yoktu.
- Kök `Dockerfile` PHP 8.3 CLI + SQLite ile mevcut Laravel demo dağıtımını çalıştırıyor.
- `.github/workflows/ci.yml` PHP 8.3, Node.js 22, PHPUnit ve eski Vite build'ini doğruluyor; bu CI yeni React/Java uygulamasının kabul kanıtı değildir.
- `public/dist/img/logo.svg` 29 Harf işaretini içeriyor ancak metni “AVM B2B”. B2C storefront için doğrudan onaylı marka varlığı sayılmayacak; N02'de görsel olarak doğrulanacak ve gerekirse geçici “29 Harf AVM” yazı logosu kullanılacak.
- Mevcut Laravel dosyaları, demo Dockerfile, kök `package.json` ve PHP CI bu ADR kapsamında değiştirilmez.

## Karar

Yeni uygulama sınırları:

| Yol | Sorumluluk |
|---|---|
| `apps/storefront` | Müşteri B2C mağazası; Next.js App Router, SSR/SEO, gezinme ve BFF/session sınırı |
| `apps/admin` | 29 Harf personel arayüzü; Next.js, rol bazlı operasyon ekranları |
| `packages/ui` | Ortak React bileşenleri, tasarım token'ları ve marka varlıkları |
| `services/commerce-api` | Spring Boot ticaret API'si; iş kuralları, güvenlik, worker/outbox ve kalıcılık |
| `contracts/openapi` | OpenAPI kaynağı, şema kuralları ve frontend için tipli istemci üretim girdisi |
| `infra` | Yerel Docker Compose ve ortama özgü altyapı tanımları; uygulama secret'ları burada tutulmaz |

İlk sürüm modülleri ayrılmış tek Spring Boot backend içinde kalır. Next.js katmanı fiyat, stok, sipariş veya yetki iş kurallarını kopyalamaz. Tarayıcı PostgreSQL, Redis, Elasticsearch veya Netsis'e doğrudan erişmez.

## Sürüm tabanı

25 Eylül 2026 resmi yayınlarına göre N01 için başlangıç tabanı:
- Node.js `24.21.0` LTS.
- Next.js `16.3.6` Active LTS. 30 Eylül 2026 için `16.3.7` güvenlik sürümü duyurulduğundan N01 scaffold edilmeden hemen önce yeniden kontrol edilip güvenli patch sabitlenecek.
- React `19.3`.
- JDK `25` LTS.
- Spring Boot `4.1.1`; resmi sistem gereksinimleri Java 17–26 uyumluluğunu bildiriyor.

Sürümler semver aralığıyla gevşek bırakılmayacak; lockfile, Maven Wrapper ve CI/runtime image etiketleriyle sabitlenecek. Güvenlik patch'i çıktığında aynı major/minor içinde kontrollü yükseltme yapılacak.

## Paketleme ve komut planı

Kök legacy `package.json` korunacağı için yeni web uygulamaları N01'de kendi `package.json` + `package-lock.json` dosyalarını taşıyacak. `packages/ui` yerel paket olarak tüketilecek; yeni frontend bağımlılık kurulumu legacy Vite ağacına karıştırılmayacak.

Planlanan geliştirici komutları:

```bash
# Storefront
npm ci --prefix apps/storefront
npm run dev --prefix apps/storefront
npm run typecheck --prefix apps/storefront
npm run build --prefix apps/storefront

# Admin
npm ci --prefix apps/admin
npm run dev --prefix apps/admin
npm run typecheck --prefix apps/admin
npm run build --prefix apps/admin

# Commerce API
./services/commerce-api/mvnw -f services/commerce-api/pom.xml test
./services/commerce-api/mvnw -f services/commerce-api/pom.xml spring-boot:run

# Yerel servisler
docker compose -f infra/compose.dev.yml up -d
docker compose -f infra/compose.dev.yml down
```

N01 sırasında gerçek dosyalar oluşturulduğunda komutlar temiz checkout üzerinde çalıştırılarak doğrulanacak; bu ADR yalnız çalışma alanı ve komut sözleşmesini belirler.

## CI ayrımı

Mevcut `CI / verify` işi legacy Laravel için korunur. N01'de frontend ve backend için ayrı işler eklenir:
- storefront: install, lint/typecheck, test, build;
- admin: install, lint/typecheck, test, build;
- commerce-api: Maven verify, PostgreSQL/Testcontainers, health smoke;
- contract: OpenAPI doğrulama ve tip üretim drift kontrolü.

Legacy PHP işinin başarılı olması yeni uygulama kabul kanıtı sayılmaz.

## Veri ve entegrasyon sınırları

- Yeni uygulama mevcut Laravel DB şemasına runtime bağımlılığı kurmaz.
- PostgreSQL yeni B2C uygulamasının işlemsel veritabanıdır; Flyway migration kullanılır.
- Netsis'e doğrudan DB yazımı yapılmaz.
- Secret veya gerçek müşteri verisi repoya yazılmaz.
- Fixture/test double gerçek Netsis veya ödeme sağlayıcısı kabulünün yerine geçmez.
- Para hesabı Java `BigDecimal` ve PostgreSQL `NUMERIC` ile yapılır.

## Sonuç

N00 çalışma alanı oluşturulduktan sonra N01, bu sınırlar içinde scaffold ve çalışır geliştirme ortamını kurar. Mevcut Laravel uygulamasının dosyaları bu karar nedeniyle taşınmaz veya silinmez.
