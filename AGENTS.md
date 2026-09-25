# 29 Harf B2C geliştirme kuralları

Bu repository'nin hedefi **29 Harf için tek satıcılı B2C/perakende e-ticaret uygulamasıdır**.

## Değişmez sınırlar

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
- Migration çalışmaları mevcut veriyi korumalıdır. `migrate:fresh` yalnız açıkça boş yerel/test veritabanında kullanılabilir.

## İlk okuma sırası

B2C geliştirme oturumunda:
1. `docs/gpt-5.6/README.md`
2. `docs/gpt-5.6/ILERLEME.md`
3. Seçilen iş için `docs/gpt-5.6/GOREVLER.md`
4. Netsis işi varsa `docs/gpt-5.6/NETSIS_ENTEGRASYON.md`

Kod yazmadan önce güncel `main` commit'ini, açık PR'ları ve mevcut uygulama kodunu kontrol et. Yapılmış işi tekrar etme.

## Teknoloji yönü

- PHP 8.3+, Laravel 13, Livewire 4 ve Vite/Tailwind mevcut ana stack'tir.
- İlk aşamada modular monolith yaklaşımı kullanılır. Trafik/operasyon ihtiyacı kanıtlanmadan mikroservis, Kafka veya Kubernetes eklenmez.
- Uzun süren Netsis, e-posta, görsel ve arama indeksleme işleri queue üzerinden yürütülür.
- İlk ~1.000 ürün için iyi indekslenmiş SQL katalog yeterlidir. Ürün sayısı ve arama gereksinimi büyüdüğünde Laravel Scout + uygun arama motoru değerlendirilebilir.
