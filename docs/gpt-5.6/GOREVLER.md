# GPT-5.6 görev kartları — React/Java yeniden kurulum

Güncelleme: 26 Eylül 2026. N00–N23 ana kabul kartları korunur; arşivdeki T görevleriyle aynı iş sayılmaz. Durumun kaynağı [ILERLEME.md](ILERLEME.md), ürün kapsamı [YOL_HARITASI.md](YOL_HARITASI.md), güncel uygulanacak sıra ve ayrıntılı kalan işler [UYGULAMA_PLANI.md](UYGULAMA_PLANI.md) R00–R16 paketleridir. N00–N13 için mevcut kodu yeniden yazma; R00 ile main ve açık PR durumunu kontrol et. N16/N18/N19 kısmi uygulamalarının tam kabulünü ayrıca tamamla.

## Uygulama kuralı

Bağımlılıklar başlama önkoşullarıdır; kartta belirtilen ek nihai kabul koşulları da bitiş için zorunludur. Fixture ile yerel geliştirme, gerçek dış servis kabulünü tamamlamaz. Bir görev dış bilgi bekliyorsa bağımsız hazır işe geç. Yeni kod mevcut apps/storefront, apps/admin, packages/ui, services/commerce-api, contracts/openapi ve infra dizinlerinde geliştirilir; her kartta güncel uygulama ve açık PR yeniden kontrol edilir.

## N00 — Mevcut durumu kaydet ve yeni çalışma alanını hazırla

**Öncelik:** P0  
**Bağımlılık:** Yok

**Uygulama:** Güncel main, açık PR, Dockerfile, CI ve mevcut logo dosyasını incele. apps/storefront, apps/admin, services/commerce-api, packages/ui, contracts/openapi ve infra dizin sınırlarını ADR ile kaydet. 27 Eylül 2026 kararıyla eski B2B dosyaları kaldırılmıştır; yeni uygulama sınırlarını koru.

**Kabul ölçütleri:** Mevcut uygulama ve demo dağıtımı bozulmaz; yeni dizinlerin sorumlulukları, sürüm seçimi ve geliştirme komutlarının planı belgelenir.

**Doğrulama:** Git diff ve dizin/konfigürasyon incelemesi; çalıştırılmayan komutlar açıkça yazılır.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N01 — React/Next.js ön yüz ve Java/Spring Boot temelini kur

**Öncelik:** P0  
**Bağımlılık:** N00

**Uygulama:** Desteklenen uyumlu Node.js, Next.js, React, JDK ve Spring Boot sürümlerini resmi kaynaklarla doğrula ve sabitle. Next.js App Router/TypeScript, Spring Boot REST API, PostgreSQL/Flyway, Docker Compose geliştirici ortamı ve ayrı CI işleri oluştur. OpenAPI sözleşmesini ve tipli istemci üretimini kur.

**Kabul ölçütleri:** Yeni mağaza ve API belgelenmiş komutlarla açılır; health endpoint çalışır; temiz ortam build, TypeScript ve backend kontrolleri geçer. CI eski PHP kontrolünü yeni uygulamanın kanıtı saymaz.

**Doğrulama:** Frontend build/typecheck; API smoke; PostgreSQL üzerinde migration ve Testcontainers entegrasyon testi.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N02 — 29 Harf tasarım sistemini oluştur

**Öncelik:** P0  
**Bağımlılık:** N01

**Uygulama:** packages/ui içindeki BrandLogo bileşenini ve yetkili 29 Harf B2C marka varlıklarını kullan; onaylı logo yoksa geçici yazı logosunu koru ve varlık ihtiyacını kaydet. Güncel rakip masaüstü/mobil referanslarını incele. Renk, tipografi, boşluk, ikon, buton, input, ürün kartı, drawer ve header bileşenlerini packages/ui içinde kur.

**Kabul ölçütleri:** 29 Harf kimliğinde tutarlı bileşen galerisi; 390 px ve 1440 px görüntü kanıtı; klavyeyle kullanılabilir menü ve modal; rakip logo/marka varlığı bulunmaz.

**Doğrulama:** Tarayıcı incelemesi, odak/kontrast kontrolleri ve temel görsel karşılaştırma.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N03 — Ana sayfa, kategori ve ürün detay önizlemesini bitir

**Öncelik:** P0  
**Bağımlılık:** N02

**Uygulama:** Trendyol katalog/arama yerleşimi ile Hepsiburada ürün bilgisi yaklaşımını birleştir. Üst arama, mega menü, kategori kısayolları, kampanyalar, ürün kartları, filtre paneli, galeri ve mobil sabit satın alma alanı oluştur. Fixture verileri OpenAPI sözleşmesine uysun; yalnız demo/test ortamında çalışsın.

**Kabul ölçütleri:** Bağlantıları çalışan üç sayfa masaüstü ve mobilde gezilebilir; loading/empty/error durumları vardır. Demo verileri gerçek stok, indirim, değerlendirme veya tamamlanmış satış gibi üretime çıkmaz.

**Doğrulama:** Playwright ile ana sayfa → liste → detay akışı; mobil taşma, menü, filtre drawer ve ekran görüntüsü kontrolü.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N04 — Katalog ve görsel veri modelini kur

**Öncelik:** P0  
**Bağımlılık:** N01

**Uygulama:** Product/SKU, kategori ağacı, marka, özellik, varyant, sıralı görsel, slug, yayın durumu, ERP dış kimliği ve senkronizasyon kayıtlarını PostgreSQL'de modelle. S3 uyumlu görsel depolama adapter'ı, boyut/tür doğrulaması ve CDN URL politikası ekle. Mevcut PHP modelini iş kuralı referansı olarak incele.

**Kabul ölçütleri:** Migration tekrar kurulabilir; benzersiz ERP kimliği ve slug kısıtları vardır; yayınlanmamış ürün public API'ye çıkmaz; görsel sırası ve varyant seçimi korunur.

**Doğrulama:** DB migration/constraint testi; public API görünürlük testi; görsel yükleme doğrulaması.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N05 — Netsis sözleşmesi ve dayanıklı senkronizasyon çekirdeği

**Öncelik:** P0  
**Bağımlılık:** N04

**Uygulama:** Java CatalogGateway, disabled adapter, test doubles, full/delta sync, versiyon kontrolü, retry/backoff ve sync kayıtlarını uygula. Aynı SKU için eşzamanlı işlemleri koru. PostgreSQL outbox/job tablosundan kalıcı worker işlemleri başlat; doğrudan ERP DB yazımı yapma.

**Kabul ölçütleri:** Tekrar ve eşzamanlı sync duplicate üretmez; eski olay yeni veriyi ezmez; yarım/hatalı full sync ürünleri topluca silmez; SEO/görsel/yayın kararı korunur; servis kapalıysa sahte başarı yoktur.

**Doğrulama:** Sahte gateway ile contract testi; paralel sync ve worker yeniden başlatma testi.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N06 — Gerçek Netsis katalog bağlantısını doğrula

**Öncelik:** P0  
**Bağımlılık:** N05

**Uygulama:** Gerçek Netsis sürümü, REST/NetOpenX erişimi, firma/şube/depo ve perakende fiyat listesiyle adapter uygula. NetOpenX Windows/COM gerektiriyorsa ayrı Windows bridge gereksinimini belgeleyip desteklenen ortamda doğrula; Linux Java içinde doğrudan çalışacağını varsayma.

**Kabul ölçütleri:** Yetkili test ortamında ürün/fiyat/stok ve delta okunur; KDV ve depo eşlemesi doğrulanır. Bu bilgiler yoksa DIS_BAGIMLILIK yazılır; N03 ve diğer fixture çalışmaları sürer.

**Doğrulama:** EXT: redakte edilmiş gerçek test istek/yanıt kanıtı; iki tekrar sync ve hata kurtarma testi.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N07 — Mağazayı gerçek katalog API'sine bağla

**Öncelik:** P0  
**Bağımlılık:** N03, N04

**Uygulama:** Sunucuda render edilen kategori/ürün sayfalarını tipli API'ye bağla; slug, pagination, aktiflik ve yayın sınırını uygula. Redis ile yalnız kamuya açık katalog cache'i ve geçersizleştirme ekle. Kişisel fiyat/sepet/hesap verisini ortak cache'e koyma.

**Kabul ölçütleri:** Test kataloğu DB → API → ekran zincirinde görünür; fiyat/ürün güncellemesi cache sonrası doğru görünür; B2B fiyat alanı HTML/JSON'a sızmaz. Gerçek katalog kabulü N06 ile ayrıca yapılır.

**Doğrulama:** API+browser entegrasyonu; yayın dışı ürün ve cache geçersizleştirme testi.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N08 — Elasticsearch arama ve filtreleri

**Öncelik:** P0  
**Bağımlılık:** N05, N07

**Uygulama:** Türkçe arama, barkod/SKU tam eşleşmesi, öneri, yazım hatası toleransı, kategori/marka/fiyat/özellik filtreleri ve kararlı sıralama kur. İndeks güncellemelerini outbox üzerinden yap; sıfırdan indeksleme ve alias değişimi ekle.

**Kabul ölçütleri:** Filtreler birleşir ve URL'de korunur; sayfalar duplicate/atlama üretmez; yayın dışı ürün görünmez. İndeks stok/fiyatı ödeme kaynağı olarak kullanılmaz; motor arızası kontrollü hata/SQL fallback üretir.

**Doğrulama:** Elasticsearch entegrasyon testi; Türkçe örnek sorgular, yeniden indeksleme ve motor kapalı senaryosu.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N09 — Müşteri hesabı, adres ve favoriler

**Öncelik:** P0  
**Bağımlılık:** N01

**Uygulama:** E-posta/parola hesabı, doğrulama, parola sıfırlama, adres defteri ve kalıcı favoriler uygula. Spring Security ile yetkiyi backend'de uygula; güvenli cookie/session, CSRF, rate limit ve nesne sahipliği kontrolü kur. JWT'yi localStorage'a koyma.

**Kabul ölçütleri:** Cari kodu gerekmeyen üyelik; kullanıcı yalnız kendi adres/favorilerine erişir; sıfırlama token'ı tek kullanımlı ve süreli; giriş/çıkış oturumu doğru yenilenir.

**Doğrulama:** İki kullanıcıyla erişim izolasyonu, CSRF, rate limit ve parola sıfırlama testleri.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N10 — Para, KDV, indirim ve kargo hesaplama çekirdeği

**Öncelik:** P0  
**Bağımlılık:** N04

**Uygulama:** Java BigDecimal ve PostgreSQL NUMERIC kullan. TRY, KDV dahil perakende gösterim, yuvarlama, indirim sırası ve kargo tarifesini merkezi fiyatlama servisine koy. Kupon başlangıç/bitiş/kullanım limitleri ve eşzamanlı tüketimi tanımla.

**Kabul ölçütleri:** İstemci toplamına güvenilmez; satır/net/vergi/indirim/kargo/genel toplam tutarlıdır; geçersiz/bitmiş kupon reddedilir. Gerçek Netsis fiyat semantiği N06 ile doğrulanır.

**Doğrulama:** Kuruş sınırları, çoklu adet, indirim+KDV ve paralel kupon kullanım testleri.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N11 — Misafir ve kullanıcı sepeti

**Öncelik:** P0  
**Bağımlılık:** N07, N09, N10

**Uygulama:** Sunucuda kalıcı misafir sepeti, kullanıcı sepeti, girişte deterministik birleştirme, SKU/adet sınırları ve fiyat/stok değişimi bildirimlerini kur.

**Kabul ölçütleri:** Tekrar giriş/merge miktarı ikiye katlamaz; başka sepet okunamaz; kapanıp açılan tarayıcıda sepet korunur; değişen fiyat açıkça gösterilir.

**Doğrulama:** Guest → login merge, eşzamanlı sekmeler ve fiyat/stok değişimi browser/API testleri.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N12 — Checkout ekranları

**Öncelik:** P0  
**Bağımlılık:** N11

**Uygulama:** Teslimat/fatura adresi, kargo seçenekleri, kupon ve koşul sürümü kabulünü uygula. Müşteri geri dönünce formu koru; hata alanına odaklan. Gerçek teslimat ücreti/tarihi bilinmiyorsa uydurma.

**Kabul ölçütleri:** Mobilde adres → teslimat → ödeme adımları tamamlanır; sunucu doğrulaması zorunludur; sipariş teklifi güncelliğini kaybedince yeniden hesaplanır.

**Doğrulama:** Mobil Playwright; eksik adres, değişen tutar, oturum süresi ve bağlantı hatası senaryoları.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N13 — Sipariş, stok rezervasyonu ve ödeme domain modeli

**Öncelik:** P0  
**Bağımlılık:** N10, N11

**Uygulama:** Order, OrderLine snapshot, adres snapshot, PaymentAttempt, Reservation ve durum makinelerini kur. Checkout idempotency key, DB transaction, stok yarışı, rezervasyon süresi ve geç gelen ödeme politikasını uygula. B2B/cari borçlandırma davranışını yeni akışa taşıma.

**Kabul ölçütleri:** Son ürün iki alıcıya satılmaz; tekrar gönderim ikinci sipariş oluşturmaz; fiyat ve adres snapshot'ı değişmez; süresi dolmuş rezervasyona gelen tahsilat uzlaştırma/geri ödeme işine alınır.

**Doğrulama:** PostgreSQL paralel transaction, worker retry, timeout ve geç ödeme testleri.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N14 — Gerçek ödeme sağlayıcısı ve 3D Secure

**Öncelik:** P0  
**Bağımlılık:** N12, N13

**Uygulama:** PaymentGateway sözleşmesi ve seçilen sağlayıcının hosted/tokenized ödeme adapter'ı. İmzalı webhook, event deduplication, tutar/para birimi eşlemesi ve reconciliation kur. Kart verisini uygulamada saklama.

**Kabul ölçütleri:** Gerçek sandbox'ta başarı, ret, 3DS iptal, timeout ve tekrar webhook doğrulanır. Tarayıcı başarı dönüşü tek başına siparişi ödendi yapmaz; hesap yoksa EXT kısmı DIS_BAGIMLILIK.

**Doğrulama:** Provider sandbox kanıtı; sahte/geç/tekrar webhook ve tutar uyuşmazlığı testleri.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N15 — Netsis sipariş aktarımı ve fatura bağlantısı

**Öncelik:** P0  
**Bağımlılık:** N06, N13

**Uygulama:** Doğrulanmış ödeme/iş kuralı sonrası kalıcı outbox ile Netsis'e aktar. Sabit dış sipariş anahtarı, belge kimliği, timeout sonrası sorgulama/uzlaştırma ve operasyon retry ekranı kur. Fatura/e-arşiv sahipliğini ve müşteri eşlemesini gerçek ortamda doğrula.

**Kabul ölçütleri:** Aynı sipariş tek Netsis belgesine karşılık gelir; ERP kesintisi tahsilatı/siparişi kaybettirmez; müşteriye gerçek aktarım durumu gösterilir. Canlı kabul N14 doğrulamasını da gerektirir.

**Doğrulama:** EXT: gerçek test belgesi ve tekrar/timeout kurtarma; PII içermeyen kanıt.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N16 — Hesabım, sipariş geçmişi ve kargo

**Öncelik:** P0  
**Bağımlılık:** N09, N13

**Uygulama:** Sipariş detay/timeline, paket/taşıyıcı/takip, kontrollü iptal ve destek alanları kur. İlk sürüm personelin doğrulanmış takip bilgisi girebildiği akış; taşıyıcı API'si ayrı adapter.

**Kabul ölçütleri:** Müşteri kendi siparişini ve takip geçmişini görür; yetkisiz erişim reddedilir; sevk edilmiş sipariş yanlışlıkla iptal edilemez; sahte takip linki üretilmez.

**Doğrulama:** Rol/sahiplik, çoklu paket ve sipariş durum geçişi testleri; API kullanılacaksa EXT.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N17 — Satır bazlı iade ve geri ödeme

**Öncelik:** P0  
**Bağımlılık:** N14, N16

**Uygulama:** İade talebi, adet/satır, neden, fiziksel kabul, kargo ve parasal refund durumlarını ayır. Kupon/kargo/KDV dağıtımını ve kısmi iadeyi uygula; stok geri girişi Netsis ile uzlaştırılır.

**Kabul ölçütleri:** Aynı iade iki kez refund üretmez; iade toplamı tahsilatı aşmaz; sırf talep açıldı diye stok artmaz; provider ve Netsis hataları görünürdür.

**Doğrulama:** Kısmi/tam/tekrar iade; paralel refund limit testi ve sandbox geri ödeme kanıtı.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N18 — Bildirimler ve kalıcı arka plan işleri

**Öncelik:** P0  
**Bağımlılık:** N09, N13

**Uygulama:** Doğrulama, parola, sipariş, kargo ve iade e-postaları; outbox, retry/backoff, başarısız iş kuyruğu ve operasyon yeniden deneme kur. E-posta sağlayıcısını adapter ile ayır.

**Kabul ölçütleri:** İşlem commit olmadan mesaj gitmez; yeniden başlayan worker işi kaybetmez; aynı olayın tekrar işlenmesi mantıksal olarak ikinci bildirim oluşturmaz; harici servis sınırları belgelenir.

**Doğrulama:** Worker crash/retry ve şablon testleri; kontrollü alıcıyla gerçek e-posta EXT testi.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N19 — 29 Harf yönetim paneli

**Öncelik:** P0  
**Bağımlılık:** N02, N04, N09, N13

**Uygulama:** apps/admin üzerinde katalog/görsel/yayın/kampanya, sipariş, personel rolleri, sync hata ve audit ekranlarını kur. İade/kargo/entegrasyon ekranlarını N15-N18 tamamlandıkça bağla. Admin yetkisi sadece UI'de kalmasın.

**Kabul ölçütleri:** Yönetim/depo/destek/içerik rolleri backend'de ayrılır; fiyat kaynağı Netsis olan alanlar izinsiz elle ezilmez; tüm kritik değişikliklerde audit vardır. Tam kabul N15,N16,N17,N18 gerektirir.

**Doğrulama:** Her rolle olumlu/olumsuz API+browser akışı; dosya yükleme ve audit doğrulaması.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N20 — SEO, performans ve erişilebilirlik

**Öncelik:** P0  
**Bağımlılık:** N07, N08, N12, N16

**Uygulama:** Canonical, sitemap, robots, gerçek Product/Breadcrumb structured data, metadata, responsive görseller ve CDN kur. Yetkili sayfaları indeks dışı bırak. Mobil yükleme, klavye erişimi, hata izleme ve kişisel veri redaksiyonunu tamamla.

**Kabul ölçütleri:** Kontrollü ölçümde LCP ≤2.5 s, CLS ≤0.1 hedeflenir; gerçek INP ≤200 ms saha hedefi olarak izlenir, saha verisi yoksa geçti denmez. Sahte puan/stok/fiyat yapılandırılmış veriye yazılmaz.

**Doğrulama:** Browser/erişilebilirlik taraması, SEO çıktı kontrolü; cihaz/ağ/katalog boyutu belirtilmiş performans raporu.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N21 — Veri geçişi, yedekleme ve yayın operasyonu

**Öncelik:** P0  
**Bağımlılık:** N06, N14, N15, N17, N18, N19

**Uygulama:** Staging/production ayrımı, secret yönetimi, sağlık kontrolleri, log/metric/alarmlar, backup/restore ve cutover/rollback runbook'u hazırla. B2C PostgreSQL için sürüm geçişi, dry-run ve sayım/tutar uzlaştırmasını doğrula. Ürün aktarımını doğrulanmış Netsis sözleşmesine göre yap; eski cari hesap veya parola aktarımını bu görevin varsayımı yapma.

**Kabul ölçütleri:** Dry-run migration sayım/tutar/kimlik uzlaştırması geçer; yedekten geri yükleme denenir; çift sipariş/senkronizasyon yazımı engellenir. Canlı B2B ve Netsis tarihi bozulmaz.

**Doğrulama:** Ayrı staging DB'de migration+restore; önceki sürüme dönüş ve yeni siparişlerin korunması provası.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N22 — Uçtan uca satış açılışı

**Öncelik:** P0  
**Bağımlılık:** N06, N08, N14, N15, N16, N17, N18, N19, N20, N21

**Uygulama:** Aynı release candidate üzerinde anonim gezinme → kayıt → sepet → ödeme → Netsis → kargo → iade/refund zincirini doğrula. Mobil, erişim izolasyonu, stok yarışı ve dış servis kesintilerini kapsa. Yayın öncesi işletmenin gerçek kargo/iade/fatura ve müşteri metinlerini tamamla.

**Kabul ölçütleri:** Açık P0 hata yok; gerçek sandbox kanıtları, migration/restore ve izleme hazır. Demo provider/fixture ile gerçek satış açılmaz; yayın eylemi ve sonucu kaydedilir.

**Doğrulama:** Tek commit kimliğine bağlı API, DB, Playwright, EXT ve operasyon kabul raporu.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.

## N23 — Satış sonrası büyüme

**Öncelik:** P1  
**Bağımlılık:** N22

**Uygulama:** Doğrulanmış alışveriş yorumu, ürün soru-cevap, gelişmiş kupon/kampanya, öneriler, izinli bildirimler ve isteğe bağlı Trendyol/Hepsiburada satış kanalı adapter'ları. Ölçülen dar boğazlarda servis ayrımı, Kafka/Kubernetes için ADR hazırla.

**Kabul ölçütleri:** Her ek özellik gerçek veri ve ölçümle doğrulanır; sahte yorum/popülerlik yoktur; çok satıcılı sistem bu kapsamda eklenmez.

**Doğrulama:** Özelliğe özel kabul, kanal sandbox ve kapasite ölçümü.

**Teslim kaydı:** Değişen dosyalar, commit/PR, çalıştırılan kontroller, kanıt, kalan engel ve sonraki hazır görev ILERLEME.md'ye yazılır.
