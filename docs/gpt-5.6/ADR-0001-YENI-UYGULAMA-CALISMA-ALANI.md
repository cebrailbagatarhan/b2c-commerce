# ADR-0001 — React/Java çalışma alanı

- Durum: Kabul edildi; 27 Eylül 2026 kullanıcı kararıyla güncellendi.
- İlk karar: 25 Eylül 2026, N00.

## Karar

Repo tek satıcılı 29 Harf AVM B2C mağazasıdır. İlk geçişte korunan Laravel/Livewire uygulaması, cari/bayi özellikleri, PHP CI ve kök PHP Dockerfile artık kaldırılmıştır. Önceki karar ve kod Git geçmişinde bulunur.

| Yol | Sorumluluk |
|---|---|
| apps/storefront | Next.js müşteri mağazası ve BFF |
| apps/admin | Next.js personel paneli |
| packages/ui | Ortak React bileşenleri ve marka |
| services/commerce-api | Java/Spring Boot iş kuralları, güvenlik ve kalıcılık |
| contracts/openapi | API sözleşmesi ve tip üretimi |
| infra | Altyapı tanımları |

Frontend uygulamaları ve sözleşme paketi kendi package-lock dosyalarını kullanır. Kök package.json yalnız ortak komutları yönlendirir; bağımlılık içermez. Platform CI bu uygulamaları doğrular. Her servis kendi Dockerfile.railway dosyasıyla repo kökü build bağlamından dağıtılır.

## Sınırlar

- İş kuralları modülleri ayrılmış tek Spring Boot backend'dedir; Next.js bunları kopyalamaz.
- PostgreSQL/Flyway işlemsel veridir; Redis ve Elasticsearch yeniden üretilebilir yardımcı katmanlardır.
- Netsis desteklenen API üzerinden bağlanır; doğrudan ERP veritabanına yazılmaz.
- Eski cari/bayi hesabı tüketici hesabına otomatik çevrilmez; tüketici üyeliği e-posta temellidir.
- Gerçek sağlayıcı kabulü test doubles ile tamamlanmış sayılmaz.
- Repo temizliği sunucu dağıtımı, canlı veritabanı silme veya veri taşıma işlemi değildir.

Komutlar ve servis adresleri için [kök README](../../README.md) esas alınır. Çalışan sürümler uygulama manifestleri, lockfile, Maven Wrapper ve CI'da sabittir.
