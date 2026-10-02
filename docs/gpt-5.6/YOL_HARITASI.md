# 29 Harf AVM — sıfırdan mağaza yol haritası

Tarih: 25 Eylül 2026. Bu belge kullanıcının yeni teknoloji ve tasarım kararını esas alır. Repository adı 29harf-b2b-laravel olarak kalabilir; yeni uygulamanın teknoloji tercihini repository adı belirlemez.

## 1. Bağlayıcı ürün kararı

29 Harf AVM, Trendyol ve Hepsiburada'ya yerleşim ve alışveriş deneyimi bakımından yakın, 29 Harf'in logosu, renkleri, ürünleri ve içerikleriyle çalışan tek satıcılı B2C mağazadır. Kullanıcı yeni geliştirmede Laravel/PHP yaklaşımının bırakılmasını ve bu şirketlerin kullandığı teknolojiler esas alınarak yeniden kurulmasını istedi.

Bu karar önceki Laravel/Livewire geliştirme planını değiştirir. 27 Eylül 2026 talimatıyla eski B2B kodu bu repodan kaldırılmıştır; geliştirme React/Java uygulamasında sürer. Şirketin ayrı canlı B2B ortamında işlem yapılmaz. Eski sistemin cari/bayi/fiyat davranışları yeni tüketici hesabına taşınmaz. Yaklaşık 1.000 ürünle başlayıp daha büyük katalogları destekleyecek model kurulur. Para birimi TRY, satıcı 29 Harf AVM'dir.

## 2. Teknoloji kararı ve kanıt sınırı

| Katman | Seçim | Sorumluluk |
|---|---|---|
| Mağaza | React + TypeScript + Next.js App Router | SSR sayfalar, SEO, gezinme, kullanıcı deneyimi |
| Personel paneli | React + TypeScript + Next.js | Rol bazlı operasyon ekranları |
| İş kuralları/API | Java + Spring Boot + Spring Security | Katalog, hesap, sepet, fiyatlama, sipariş, ödeme |
| Kalıcı veri | PostgreSQL + Flyway | İşlemsel veri, migration, kısıtlar |
| Cache | Redis | Kamuya açık katalog cache'i ve geçersizleştirme |
| Ürün arama | Elasticsearch | Türkçe arama, öneri, filtre ve sıralama |
| Görseller | S3 uyumlu nesne depolama + CDN | Görsel yükleme, boyutlar, dağıtım |
| Tasarım paketi | Ortak React bileşenleri + CSS Modules/tasarım değişkenleri | Tek tasarım sistemi |
| Kalıcı işler | PostgreSQL outbox/job + Spring worker | Netsis, indeksleme, bildirim ve retry |
| Kurulum/CI | Docker + GitHub Actions | Yerel ortam, doğrulama, sürüm paketi |
| Test | JUnit/Testcontainers + frontend bileşen testleri + Playwright | DB/API, UI ve uçtan uca kabul |

Java/Spring Boot ve React/TypeScript seçimleri şirketlerin yayımladığı teknoloji örnekleriyle örtüşür. Next.js ve tamamlayıcı parçalar bu proje için seçilmiştir; iki şirketin tüm güncel iç mimarisinin birebir kopyası olduğu iddia edilmez. Go da Trendyol kaynaklarında vardır; ilk sürümde Java'ya ek bir Go servis katmanı gerekmiyor.

Kaynaklar (25 Eylül 2026'da incelendi):
- [Trendyol Storefront International — React ve TypeScript](https://medium.com/trendyol-tech/the-branching-strategy-that-we-use-as-storefront-international-team-1bda695a042e)
- [Trendyol — Java/Spring Boot ve Go deneyimi](https://medium.com/trendyol-tech/our-first-go-language-experience-in-trendyol-9f835fb53d26)
- [Hepsiburada Voltran — React/Node.js](https://github.com/hepsiburada/VoltranJS)
- [Hepsiburada — Java tabanlı backend örneği](https://medium.com/hepsiburadatech/the-ai-powered-backend-that-solved-our-deduplication-nightmare-8cf9e238eb07)
- Tasarım referansları: [Trendyol](https://www.trendyol.com/) ve [Hepsiburada](https://www.hepsiburada.com/).

Bu kaynaklar farklı ekiplerin farklı tarihlerdeki paylaşımlarıdır; içlerinde geçen eski runtime sürümleri kurulmaz. Uygulama başlangıcında resmi belgelerden desteklenen uyumlu sürümler doğrulanıp lockfile/wrapper/image etiketleriyle sabitlenir.

## 3. Kod ve uygulama sınırları

| Hedef yol | Sorumluluk |
|---|---|
| apps/storefront | Müşteri mağazası |
| apps/admin | 29 Harf personel paneli |
| packages/ui | Ortak tasarım bileşenleri ve marka varlıkları |
| services/commerce-api | Java/Spring Boot modülleri ve worker'lar |
| contracts/openapi | API sözleşmesi ve tipli istemci üretimi |
| infra | Docker Compose ve ortama özgü dağıtım tanımları |
| docs/gpt-5.6 | Aktif görevler, kararlar, kanıt ve ilerleme |

Bu çalışma alanları repoda mevcuttur. Eski PHP uygulaması ve dağıtımı kaldırılmıştır. Üç uygulama servisi kendi Dockerfile.railway dosyasıyla dağıtılır; doğrulama Platform CI üzerinden yapılır. Tamamlanma durumu ilerleme kaydı ve gerçek test kanıtıyla belirlenir.

İş kuralları Spring Boot'tadır. Next.js sunucu katmanı sayfa hazırlama ve gerektiğinde BFF/session aracılığı yapar; stok, sipariş veya fiyat hesabının ikinci kopyasını üretmez. Tarayıcı PostgreSQL/Redis/Netsis'e doğrudan erişmez. Admin ve müşteri yetkileri API'de denetlenir.

İlk sürüm modülleri ayrılmış tek backend uygulamasıdır. Ürün sayısı tek başına mikroservis gerekçesi değildir. Kafka, Kubernetes ve servis ayrımı ancak ölçülmüş ihtiyaç ve operasyon kapasitesiyle sonraki ADR'ye girer.

## 4. Görsel hedef

Trendyol'un katalog/arama ve ürün keşif yoğunluğu ile Hepsiburada'nın ürün detay ve alışveriş akışı referans alınır. Marka 29 Harf AVM'dir. Ana sayfa ürün odaklı mağaza olmalıdır: geniş arama, hesap/favori/sepet, kategori mega menüsü, kategori kısayolları, kampanya alanı, ürün grupları ve güven/teslimat bilgileri.

| Ekran | Beklenen yapı |
|---|---|
| Ana sayfa | 29 Harf logo, arama, kategori menüsü, kampanya alanları, öne çıkan ürünler |
| Liste | Breadcrumb, sonuç sayısı, sıralama, masaüstü filtre sütunu, mobil filtre drawer, URL'de seçim |
| Ürün detayı | Galeri, marka/ad, varyant, KDV dahil fiyat, stok, teslimat bilgisi, sepete ekle, özellikler |
| Sepet | Adet/silme, stok/fiyat uyarısı, kupon, kargo ve tutarlı sipariş özeti |
| Checkout | Teslimat/fatura adresi, kargo, ödeme, koşul kabulü, anlaşılır hata alanları |
| Hesabım | Siparişler, takip, iadeler, adresler, favoriler, hesap güvenliği |
| Admin | Ürün/medya/kampanya, sipariş/kargo/iade, roller ve entegrasyon hataları |

Mevcut logo önce görüntülenerek doğrulanır. Rakip logo, banner veya ürün fotoğrafları projeye kopyalanmaz; 29 Harf'in yetkili varlıkları kullanılır. Mevcut logo yetersizse tasarım bloke edilmez; geçici 29 Harf AVM yazısı kullanılıp varlık ihtiyacı kaydedilir.

Mobilde yatay taşma olmayacak; menü ve filtre dokunmatik/klavyeyle kullanılacak; ürün detayında sabit satın alma alanı olacak. Masaüstü ve mobil görsel kanıt birlikte teslim edilecek. Loading, empty, error, out-of-stock ve uzun ürün adı durumları tasarımın parçasıdır. Yorum/puan/indirim sayacı gibi öğeler yalnız gerçek veri ve kuralla gösterilir.

## 5. Aşamalar ve teslimler

| Aşama | Görevler | Çıktı |
|---|---|---|
| A — Temel ve ilk görünüm | N00–N03 | Yeni ortam, tasarım sistemi, gezilebilir ana sayfa/liste/detay |
| B — Katalog | N04–N08 | PostgreSQL katalog, Netsis adapter'ı, API bağlantısı, Elasticsearch |
| C — Alışveriş | N09–N14 | Hesap/adres/favori, fiyatlama, sepet, checkout, ödeme/rezervasyon |
| D — Operasyon | N15–N19 | ERP sipariş, kargo, iade/refund, bildirim, yönetim paneli |
| E — Yayın | N20–N22 | SEO/performance, güvenlik, taşıma/rollback, uçtan uca kabul |
| F — Büyüme | N23 | Yorumlar, gelişmiş kampanya, öneriler ve satış kanalları |

Aşamalar teslim grubudur; gerçek teknik bağımlılıklar [GOREVLER.md](GOREVLER.md) içindedir. N03 ilk görünür önceliktir. N04 ve N09 gibi bağımsız işler hazır olunca sürdürülebilir. Netsis hesabı eksik diye tasarım/hesap/adapter testleri durmaz. Gerçek sağlayıcı kabulü fixture/test double ile tamamlandı sayılmaz.

## 6. Ticaret ve veri doğruluğu

- Netsis temel ürün kimliği, gerçek B2C fiyat listesi ve seçilen depo stok kaynağıdır. Yerel katalog müşteri trafiğini karşılar; her sayfa ERP'ye gitmez.
- SEO, açıklama, görsel ve yayın kararının B2C sahipliği korunur.
- B2B fiyatı otomatik perakende fiyat yapılmaz. Belirlenmemiş depo/fiyat listesi uydurulmaz.
- Java BigDecimal ve DB NUMERIC kullanılır; istemciden gelen tutar kabul edilmez.
- Sipariş ürün, fiyat, vergi, indirim ve adres snapshot'larını saklar.
- Stok rezervasyonu, tahsilat, sipariş ihracı ve refund tekrar güvenli/idempotent olur.
- Elasticsearch/Redis stok ve ödeme kararının tek doğruluk kaynağı değildir.
- Fiziksel stok, yerel rezervasyon ve Netsis'e aktarılan hareketin iki kez düşülmesini önleyen uzlaştırma kuralı gerçek entegrasyonda doğrulanır.
- Ödeme, sevkiyat ve iade durumları ayrı tutulur. Kart verileri saklanmaz; sağlayıcı bildirimleri doğrulanır.
- Secret ve müşteri verisi log/repoya yazılmaz. Test fixture'ları sentetik olur.

## 7. Geçiş ve yayına çıkış

Uygulama staging'de ayrı PostgreSQL üzerinde doğrulanır. Ürün ve stok verisi doğrulanmış Netsis sözleşmesiyle alınır; sürüm geçişleri dry-run ve sayım/tutar uzlaştırmasıyla test edilir. Eski cari hesap, bakiye veya parola aktarımı planın parçası değildir; tüketici kendi e-posta hesabını oluşturur.

Canlı geçişte yönlendirme, yazıcı sistemin kim olduğu, kuyrukların durumu, geri dönüş koşulu ve geçiş sonrası yeni siparişlerin nasıl korunacağı belgelenir. Geri dönüş yalnız eski container'ı çalıştırmak olarak kabul edilmez. Migration veri korur; veri silen komutlar yalnız açıkça boş yerel/test ortamı içindir.

N22 satış kabulü aynı commit/release üzerinde gerçek sandbox ödeme, Netsis test ortamı, stok yarışı, kargo, refund, bildirim, mobil akış, backup/restore ve izleme kanıtlarını toplar. Mock/fixture ile gerçek satış açılmaz.

## 8. GPT-5.6 çalışma düzeni

Önce [README.md](README.md), sonra [ILERLEME.md](ILERLEME.md) ve seçilen [görev kartını](GOREVLER.md) oku. Gerekli işte [NETSIS_ENTEGRASYON.md](NETSIS_ENTEGRASYON.md) geçerlidir. Güncel main ve açık PR'ları tekrar kontrol et. Yapılmış işi yineleme.

Yapılmış N00–N13 işlerini tekrar kurma; güncel kod ve kabul kanıtına göre eksik işe devam et. Yeni bir teknoloji anketi açma; bu belgedeki seçimlerle ilerle. Rutin tasarım/uygulama kararlarını al ve kaydet. Eksik dış hesabı uydurma; o bölümün engelini yazıp bağımsız işe devam et. Her teslimde değişen dosyalar, komutlar, test/browser kanıtı, kalan engel ve sonraki görevi kaydet. Çalıştırılmamış test “geçti” sayılmaz.

## 29 Eylül — koleksiyon ve karşılaştırma güncellemesi

[N25](N25_KOLEKSIYON_VE_KARSILASTIRMA.md) tarihli koleksiyon, Yakında, 2–4 ürün karşılaştırma ve yönetim akışlarını ekler. Ayrıntılı kalan işler/kabul ölçütleri N25 ve [N24](N24_KATALOG_VE_RAKIP_YOL_HARITASI.md) içindedir; öncelik varyant → etiket → import. Gerçek satış açılışı P0 kapıları devam eder.
