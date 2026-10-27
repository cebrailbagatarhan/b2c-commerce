# 29 Harf AVM geliştirme kuralları

## Aktif teknoloji kararı — 25 Eylül 2026

Kullanıcı yeni mağazanın Laravel/PHP yerine **React + TypeScript + Next.js** ön yüz ve **Java + Spring Boot** backend ile kurulmasını istedi. Bu karar eski Laravel/Livewire yönünü değiştirir. Repository adındaki laravel ifadesi eski uygulamayı tanımlar. Yeni geliştirmeyi PHP/Livewire'a yönlendirme.

Ürün: tek satıcılı B2C mağaza. Tasarım Trendyol/Hepsiburada'ya yakın alışveriş düzeni. Marka geçici olarak yapılandırılabilir varsayılan "Örnek Mağaza"dır (kullanıcı kararı, 20 Ekim 2026; gerçek ad sonra verilecek; 29 Harf adı ve logosu kullanıcıya görünen yerlerden kaldırıldı). Ad, kısa ad ve baş harfler tek yerde tutulur: arayüzde `packages/ui/src/brand.ts` (`STORE_BRAND_NAME` / `NEXT_PUBLIC_STORE_BRAND_NAME`), Java'da `store.brand-name` (`STORE_BRAND_NAME`). Marka adını veya logoyu uygulama koduna sabit yazma. React/Java ile aynı teknoloji ailesi kullanılır; şirketlerin tüm özel mimarisinin birebir bilindiği iddia edilmez.

## Railway kaldırıldı — 16 Ekim 2026

Kullanıcı talimatıyla Railway repodan çıkarıldı: Railway'e özel Dockerfile adları, Railway adreslerine giden canlı tarayıcı testi ve Railway yayın adımları kaldırıldı. Railway dosyası, ayarı, belgesi veya yayın adımı yeniden ekleme; kullanıcının açık ve yeni talimatı olmadan Railway'de deploy, redeploy, restart veya servis oluşturma yapma. Railway hesabındaki mevcut proje bu repo değişikliğiyle silinmez.

## İlk okuma sırası

1. docs/gpt-5.6/README.md
2. docs/gpt-5.6/YOL_HARITASI.md
3. docs/gpt-5.6/ILERLEME.md
4. Seçilen N görevi için docs/gpt-5.6/GOREVLER.md
5. Netsis işinde docs/gpt-5.6/NETSIS_ENTEGRASYON.md

Eski B2B uygulaması ve T görev arşivi 27 Eylül 2026 kullanıcı talimatıyla kaldırılmıştır; geçmiş sürümler Git geçmişindedir. Kod yazmadan önce güncel main, açık PR ve mevcut uygulamayı kontrol et. Yapılmış işi tekrar etme. N00–N13'te yapılmış işleri tekrar kurma; dış servis bilgisi beklerken eksik UI/contract kabul ölçütlerini tamamla.

## Uygulama yönü

- Yeni hedefler: apps/storefront, apps/admin, packages/ui, services/commerce-api, contracts/openapi, infra.
- 27 Eylül 2026 kararı: repo yalnız React/Java B2C uygulamasını içerir. Eski Laravel/Livewire, cari/bayi ekranları, PHP Dockerfile ve PHP CI kaldırılmıştır; bunları yeniden ekleme. Servislerin kendi Dockerfile dosyalarını repo kökü bağlamıyla kullan.
- PostgreSQL/Flyway, Redis, Elasticsearch ve S3/CDN yeni mimarinin parçalarıdır.
- İş kuralları Java backend'de; Next.js sayfa/BFF katmanıdır. Yetki denetimi backend'de yapılır.
- Finansal hesap Java BigDecimal ve DB NUMERIC ile yapılır.
- Kalıcı işler outbox/job tablosu ve worker ile; ilk sürüm modülleri ayrılmış tek backend'dir.
- Kafka/Kubernetes/mikroservis geçişi ölçülmüş ihtiyaçla sonraki ADR'de ele alınır.
- Runtime/framework sürümlerini resmi kaynaklardan doğrula ve sabitle.
- Her görevde test/DB/browser/EXT kanıtı ve ILERLEME.md kaydı bulunur. Eski PHP CI başarısı React/Java kabul kanıtı değildir.

## Korunan iş ve veri sınırları

- Mevcut canlı B2B sistemi bu repository'nin geliştirme kapsamı değildir. B2B kullanıcı, cari, fiyat, iskonto veya sipariş davranışını yeni B2C özelliğinin varsayımı olarak kullanma.
- B2B ve B2C yalnızca şirketin ERP katmanı olan **Logo Netsis** üzerinden aynı operasyonel kaynağa bağlanabilir. Uygulama kodları birbirine bağımlı hale getirilmez.
- Mevcut `products.fiyat1` gibi B2B kökenli alanları anonim veya B2C kullanıcıya doğrudan açma.
- B2C için ayrı storefront katalog/projection kullan. Ürün, kamuya açık fiyat ve stok Netsis'ten güvenli şekilde senkronize edilir; mağaza sayfaları her istekte ERP'ye gitmez.
- Netsis veritabanına doğrudan INSERT/UPDATE yapma. Entegrasyon Netsis REST API / NetOpenX gibi desteklenen uygulama katmanı üzerinden yapılır.
- Gerçek Netsis endpoint, firma/şube/depo, fiyat listesi, belge tipi veya kimlik bilgisi verilmediyse uydurma. Adapter ve test doubles hazırlanabilir; gerçek entegrasyon tamamlandı sayılmaz.
- Secret, kullanıcı adı, parola, token veya müşteri kişisel verisini repoya/loglara yazma.
- Ödeme, stok rezervasyonu, sipariş ihracı ve refund işlemleri idempotent tasarlanır.
- Para hesabında istemci değerlerine güvenme; sipariş toplamı sunucuda yeniden hesaplanır.
- Sipariş satırları ürün adı, SKU, fiyat, vergi, indirim ve adres gibi kritik değerleri snapshot olarak saklar.
- Flyway migration çalışmaları mevcut veriyi korumalıdır. Repo temizliği canlı sunucu veya veritabanı silme yetkisi değildir.

