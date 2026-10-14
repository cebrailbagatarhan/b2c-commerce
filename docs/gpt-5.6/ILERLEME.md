# 29 Harf AVM — yeni uygulama ilerlemesi

## 15 Ekim 2026 — 4. tur: barkod etiketi, e-fatura ve kargo iskeletleri, e-posta altyapısı, LCP

Kullanıcının "işleri sen ver, Sonnet ajanlarını çalıştırmaya devam et" talimatıyla dış bilgi gerektirmeyen dört iş seçildi.

- **Barkod etiketi (N24 K2):** admin `/etiketler` (CONTENT, WAREHOUSE, ADMIN, MANAGEMENT). Kodlar `bwip-js` 4.11.4 ile üretilir, çubuk elle çizilmez. EAN-13/EAN-8 kontrol hanesi yanlışsa etiket basılmaz ve beklenen hane gösterilir; Code 128 karakter seti doğrulanır; baştaki sıfırlar korunur. A4 (3×8, 4×10) ve termal (50×30, 58×40, 100×50 mm) şablonlar vardır. Modül genişliği yazıcının tam nokta sayısına oturtulur (203 dpi = 0,125 mm, 300 dpi = 0,0847 mm; en az 0,25 mm) ve sessiz bölgeler korunur. Çıktı kesin mm baskı CSS'i veya PDF'tir; "Test sayfası" yazıcı ölçeği ve okuyucu kontrolü içindir. Üretilen PNG bağımsız `zxing-wasm` çözücüsüyle orijinal değere geri çözülür (sıfırlı EAN-13, EAN-8, Code 128; 203/300 dpi). Gerçek yazıcı/okuyucu ile 203/300 dpi baskı testi yapılmadı. Baskı ölçeği %100 ve kenar boşluksuz olmalıdır.
- **E-fatura iskeleti (N15 iç hazırlık, V35):** `InvoiceGateway`; `INVOICE_PROVIDER=disabled` varsayılan, demo sağlayıcı yalnız önizlemede çalışır ve "DEMO" numaralı, "ÖRNEK — GEÇERSİZ BELGE" damgalı belge üretir. Siparişe en fazla bir satış belgesi oluşur (`b2c-inv:<orderKey>`); zaman aşımında yeniden göndermeden önce durum sorgulanır, sağlayıcı reddi otomatik tekrarlanmaz. Belgeler özel olduğu için CDN'de değil `invoice_document_files` tablosunda tutulur (5 MB sınır). `/faturalar`'da fatura kesme, yeniden deneme, denetimli indirme ve yalnız ADMIN'in yapabildiği, gerekçeli ve maskeli fatura bilgisi düzeltme vardır; düzeltme belge kesilmeden önce yapılabilir. Müşteri kendi belgesini indirebilir. `INVOICE_AUTO_ISSUE` varsayılan kapalıdır. İptal ve iade faturası yalnız port yer tutucusudur.
- **Kargo iskeleti (N16 iç hazırlık, V36):** `CarrierGateway`; `CARRIER_PROVIDER=disabled` iken elle kargo girişi aynen sürer. Paketlenen siparişte "Kargoya ver" kalıcı işle gönderi oluşturur (paket başına tek gönderi; zaman aşımında sorgu). Etiket alıcı adresi içerdiği için veritabanında tutulur; SUPPORT etiketi indiremez, yalnız durumu görür. `POST /api/v1/carriers/webhooks/{provider}` imza doğrular ve olayları tekilleştirir; ham gövde saklanmaz. Durumlar yalnız ileri gider (PREPARING → SHIPPED → DELIVERED); kargoya verildi/teslim edildi bildirimi bir kez gider. Müşteri takip zaman çizelgesini görür. Takip bağlantısı yalnız kargo firması https bir bağlantı verirse gösterilir, asla üretilmez. Gönderici bilgileri `CARRIER_SENDER_*` değişkenleriyle verilir; varsayılanları yoktur.
- **E-posta altyapısı ve adres değişikliği (V37):** `MailSender` portu. SMTP sonuçları sağlayıcıya teslim, kalıcı hata (DEAD), geçici hata (yeniden dene) ve belirsiz (`UNKNOWN_DELIVERY`, otomatik yeniden gönderilmez) olarak sınıflandırılır; sahte SMTP sunucusuyla test edilir. Yerel önizlemede `MAIL_PROVIDER=dev-mailbox` ile admin "Geliştirme posta kutusu" (`/gelistirme-posta`, yalnız ADMIN) gönderilen e-postaları gösterir; üretim profilinde açılamaz. Müşteri e-posta adresini mevcut parola ve yeni adrese giden onay bağlantısıyla değiştirir. Eski adrese iptal bağlantılı bildirim gider. Alınmış adres için aynı yanıt verilir. Onayda diğer oturumlar kapanır ve bekleyen bildirimler yeni adrese yönlenir. Açık nokta: onaylanmış değişiklik eski adresten geri alınamaz; ek geri alma süresi düşünülmeli.
- **Ana sayfa LCP:** kategori fotoğrafı mobilde 1280×853 kaynak yerine 828×442 WebP kaynakla ve yalnız LCP görselinde yüksek öncelikle yüklenir. Aynı laboratuvar koşullarında mobil LCP medyanı 2472 ms'den 1156 ms'ye, masaüstünde 312 ms'den 180 ms'ye indi; CLS 0.

Birleştirmede sistem durumu 14 kontrol oldu. Constructor kargo, onay ve fatura bağımlılıklarını birlikte alır. Ortam belgesi, `application.yml`, admin proxy ve admin CSS çakışmaları iki taraf korunarak çözüldü. Depo testinde isteklerin gelmesini beklemeden okunan iki kontrol düzeltildi.

Doğrulama: yerelde birleşmeden etkilenen backend sınıfları (sistem durumu, kargo, fatura, etiket, sipariş geçmişi, depo) geçti. Bir koşu Docker konteyner başlatma hatasıyla düştü, yeniden çalıştırınca geçti. Storefront/admin `tsc` ve admin `next build` temiz; Node 24 ile admin Playwright 147/147 ve admin unit 31/31. CI_SONUCU Gerçek kargo, e-fatura, e-posta sağlayıcısı ve canlı deployment yok.

## 15 Ekim 2026 — 3. dalga: fiyat alarmı, tamamlayıcı ürünler, raporlar, anomali, para iadesi iskeleti, onaylar, kalite

- **Fiyat alarmı (V28):** doğrulanmış müşteri SKU başına isteğe bağlı hedef fiyatla abone olur. `catalog_skus.public_price` düşüşünü veritabanı trigger'ı aynı transaction'da kuyruğa yazar; worker her aboneliğe tek `PRICE_DROP` bildirimi kuyruklar. Kupon/kampanya sepet düzeyinde olduğu için yalnız taban fiyat değişimi tetikler. Ürün sayfasında "Fiyatı düşünce haber ver", Hesabım'da "Fiyat alarmlarım"; KVKK dökümü ve hesap silme kapsar. `PRICE_ALERT_WORKER_ENABLED` varsayılan kapalı.
- **Tamamlayıcı ürünler (V29):** yalnız panelde elle bağlanan en fazla 12 ürün (sıra, denetim). Ürün sayfasında "Bununla birlikte kullanılır" rafı yalnız yayındaki, görünür ve fiyatlı ürünleri gösterir; otomatik öneri veya popülerlik yok.
- **Satış raporları ve anomali uyarıları (V30):** `/raporlar` (ADMIN, MANAGEMENT) yalnız PAID siparişleri İstanbul gününe göre `paid_at` ile sayar; tutarlar sipariş/satır snapshot'larından gelir. Dönem, kategori, marka, ürün, kupon, iade oranı ve yeni/tekrar müşteri sayıları yalnız toplu olarak gösterilir; CSV/XLSX/PDF indirilebilir. Kategori ve marka rapor anındaki üründen alınır, çünkü satırlarda snapshot yok. `/veri-uyarilari`: katalog senkronu ve panel düzenlemesinde büyük stok düşüşü/artışı, negatif ERP stoğu, büyük fiyat değişimi, sıfır fiyat ve açık siparişi olan SKU'nun pasifleşmesi kaydedilir; "incelendi" işareti denetimlidir. Eşikler `CATALOG_ANOMALY_*` değişkenleriyle ayarlanır. **Davranış değişikliği:** ERP negatif stok gönderirse senkron artık durmaz; stok 0 alınır ve kritik uyarı açılır.
- **Para iadesi iskeleti (N17 iç hazırlık, V31):** `PaymentGateway` iadeyi destekler; `disabled` iade almaz, demo sağlayıcı yalnız önizlemede çalışır. Tutar satır snapshot'ından hesaplanır: satır brütü indirim/kupon payı düşülmüş tutardır, kısmi iadede oranlanır, son birim kalanı alır, kargo istenirse sipariş başına bir kez iade edilir. Toplam iade, sipariş satırı kilidi altında tahsilatı aşamaz. Sağlayıcı çağrısı transaction dışında yapılır; zaman aşımında iade anahtarıyla sorgulanır, yeniden gönderilmez. İade stok değiştirmez. Müşteri yalnız "İade ödemeniz işleniyor/tamamlandı" görür.
- **Onay akışı (V32):** `/onaylar`. `APPROVAL_REFUND_THRESHOLD` (yer tutucu varsayılan 1000.00 TL, işletmeyle teyit edilecek) üstündeki iadeler ve tüm iyi niyet iadeleri ikinci kişi onayı ister. Talep eden kendi talebini onaylayamaz; yalnız ADMIN/MANAGEMENT karar verir; talepler `APPROVAL_EXPIRY_HOURS` sonra düşer. Personel işlemleri (parola sıfırlama, ADMIN yetkisi) için onay `APPROVAL_STAFF_ACTIONS_ENABLED` ile açılır ve tek yöneticili kurulum kilitlenmesin diye varsayılan kapalıdır. İyi niyet iadesi neden kodları yer tutucudur.
- **Bildirim tekrar gönderimi (V33):** e-posta sağlayıcısı çağrılmadan önce `delivery_attempted_at` ayrı transaction'da işaretlenir. Gönderildiği halde "gönderildi" işaretlenemeyen kayıt artık otomatik yeniden gönderilmez; `UNKNOWN_DELIVERY` olur ve `/bildirimler`'de operatör "Gönderildi say" veya "Yeniden gönder" der (denetimli). Sistem durumu ve Prometheus bu sayıyı izler. Kalan sınır: SMTP sağlayıcısı belirsiz bir hatayı açık hata gibi bildirirse yine yeniden denenir.
- **Kalite:** `@axe-core/playwright` 4.13.0 ile mağazada 10, panelde 12 sayfa WCAG A/AA ciddi/kritik ihlaller için taranır. Bulunan logo etiketi, klavye odağı almayan kaydırılabilir tablolar ve dört renk kontrastı sorunu düzeltildi; kural kapatılmadı. Daha önce tarayıcıda denenmemiş personel, zorunlu parola, denetim, uzlaştırma, katalog/sistem sağlığı ve belirsiz bildirim ekranlarına sahte API'li testler eklendi. Gerçek API'ye karşı hesap güvenliği, stok habercisi ve soru-cevap testleri de eklendi. CI `catalog-integration` işi demo ödeme akışını, yalnız o adımda üretilen geçici sırla ayrı bir API üzerinde dener. `/odeme-uzlastirma`'da sonuç mesajının kaybolması düzeltildi. `npm run measure:vitals` laboratuvar ölçümü (i5-12450H, Pixel 7 emülasyonu, 4× CPU, 1.6 Mbps/150 ms, fixture katalog): mobil LCP medyanı ana sayfa 2492 ms (hedefin hemen altında; kategori fotoğrafı iyileştirme adayı), kategori 1128 ms, ürün 836 ms, arama 820 ms; CLS ≤0.05. Saha INP ölçülmedi.

Birleştirmede üç ajan sistem durumu kontrol listesine ekleme yaptığı için test beklentisi 12 kontrol oldu. İade detayı ekranı iade ve erişilebilirlik değişikliklerini birlikte alır. Yeni tablolara da klavye odağı verildi. Fiyat alarmı testi yeni bildirim alanına uyarlandı. Bildirim kuyruğu vadesi gelen kayıtları artık veritabanı saatiyle seçer: uygulama ile PostgreSQL arasındaki saniyelik saat sapması yeni kayıtları bekletiyordu. Bu, 13 Ekim'deki test gevşetmesinin kalıcı çözümüdür.

Doğrulama: [PR #45](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/pull/45) CI'ında sekiz işin tamamı başarılı — commerce-api 304 Java/PostgreSQL testi (0 hata/atlama), admin 128, storefront 45 Playwright testi (erişilebilirlik dahil), DB→API→mağaza 12 test ve demo ödeme akışı 1 test, kontrat, PostgreSQL kalıcılık, yerel kurulum ve Windows başlatıcı. Yerelde storefront/admin `tsc`, admin `next build` ve admin Playwright 128/128 geçti; yerel tam backend koşusu makine kaynak sıkıntısıyla yarıda kesildi, tam paket CI'da doğrulandı. Gerçek ödeme/iade sağlayıcısı, Netsis, kargo ve e-posta yok; canlı deployment yok.

## 14 Ekim 2026 — 2. dalga: ERP aktarım iskeleti, depo, destek merkezi, ürün soru-cevap

- **ERP sipariş aktarım iskeleti (N15 iç hazırlık, V24):** `OrderExportGateway`; sipariş PAID olduğu transaction'da tek bir `order_export_jobs` kaydı açılır (harici anahtar `b2c:<orderKey>`, yük yalnız sipariş/satır/adres/fatura snapshot'larından, BigDecimal). PAYMENT_REVIEW siparişler aktarılmaz. Worker lease, üstel bekleme ve DEAD kullanır; zaman aşımında yeniden göndermeden önce harici anahtarla durum sorgular, böylece ERP'de çift belge oluşmaz. Varsayılan `ORDER_EXPORT_PROVIDER=disabled` iş tüketmeden bekletir ve başarı uydurmaz; demo gateway yalnız önizleme modunda. Admin `/erp-aktarim` (yeniden dene, referans ve notla "elle aktarıldı", denetimli), sipariş detayında ERP bloğu, sistem durumunda `order_export` kontrolü; müşteri yalnız nötr "işleme alındı" bilgisi görür. Gerçek Netsis adapter'ı, belge tipi ve müşteri eşlemesi DIS_BAGIMLILIK; V24 öncesi ödenmiş siparişler için geriye dönük aktarım kararı açıktır.
- **Depo ve toplu işlemler (V25):** `/depo` kuyruğu; BEKLIYOR → TOPLANIYOR → TOPLANDI → PAKETLENDI durumları sürüm kontrollüdür. Barkod okuyucu (klavye girişi + Enter) ile SKU/barkod doğrulamalı toplama yapılır; yanlış ürün, fazla toplama ve tekrar okutma güvenlidir. Birden çok sipariş için yazdırılabilir toplama listesi vardır. Paketlemeden sonra kargo bilgisi mevcut sipariş ekranından elle girilir (taşıyıcı API'si yok). Bu iş stok miktarını değiştirmez. Siparişlerde toplu atama ve CSV dışa aktarma (e-posta yok, formül enjeksiyonu korumalı), iadelerde onaylılar için toplu "teslim alındı" vardır; her öğe ayrı transaction'da işlenir ve denetlenir.
- **Destek merkezi (V26):** üye detayında "Zaman çizelgesi": siparişler, iadeler, bildirim durumları, günlük giriş özeti ve notlar; hash ve içerik göstermez. İç destek notlarını yalnız yazarı 15 dakika içinde düzenleyebilir, ADMIN siler; notlar müşteriye ve KVKK dökümüne girmez, hesap silinince silinir. `/destek/hazir-yanitlar` şablonlarını ADMIN/MANAGEMENT düzenler, SUPPORT kullanır. Sipariş ve müşteri notlarında hazır yanıt seçici vardır. Müşteriye mesaj `SUPPORT_MESSAGE` olarak bildirim kuyruğuna yazılır ve arayüz bunun teslim anlamına gelmediğini söyler.
- **Ürün soru-cevap (V27):** ürün sayfasında moderasyonlu "Soru & Cevap"; soru soran ad maskeli ("A*** Y."), yanıtlar "29 Harf AVM" adıyla. URL/e-posta/telefon içeren sorular, hız sınırı ve bekleyen soru sınırı uygulanır; gönderim tekrar güvenlidir. `/soru-cevap` moderasyonu (yayınla, reddet, gizle, yanıtla) denetimlidir. Hesabım'da "Sorularım". KVKK dökümüne girer; hesap silinince bekleyen/reddedilen sorular silinir, yayınlananlar "Müşteri" olarak anonimleşir. Uç nokta hata verirse ürün sayfası bozulmaz.

Birleştirmede admin menüsü (üç kez) ve sipariş detay ekranı çakışmaları iki taraf korunarak çözüldü. Destek testi, ERP bloğunun sipariş detayına eklediği isteği bekleyecek şekilde güncellendi. Depo testi, CI'da ilk turda isteğin gitmesini beklemeden son isteği okuduğu için düştü; ilgili POST'u bekleyecek şekilde düzeltildi.

Doğrulama: [PR #44](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/pull/44) CI'ında sekiz işin tamamı başarılı — commerce-api 235 Java/PostgreSQL testi (0 hata/atlama), admin 71, storefront 24 ve DB→API→mağaza 9 Playwright testi, kontrat, PostgreSQL kalıcılık, yerel kurulum ve Windows başlatıcı. Yerelde backend derleme, storefront/admin `tsc`, admin `next build` ve admin Playwright paketi (bu makinedeki Node 20 ile çalışmayan 4 Excel dışa aktarma testi hariç) geçti. Gerçek Netsis, kargo ve e-posta sağlayıcısı yok; canlı deployment yok; yeni ekranlar canlı backend'le tarayıcıda elle denenmedi.

## 14 Ekim 2026 — 1. dalga: hata düzeltmeleri, ödeme iskeleti, mağaza ve yönetim eklemeleri

13 Ekim'deki dört yönlü incelemenin (yeni özellik ×2, eksik, hata) bulguları kullanıcı isteğiyle üç dalgada uygulanıyor; bu kayıt 1. dalgadır. Durum tablosu da güncellendi; yeni `KISMEN` durumu "Durumlar" bölümünde tanımlıdır.

- **Hatalar:** personel parolası sıfırlanınca geçici parola artık ekranda kalır (önceden yeniden yükleme ile kayboluyordu). Kupon deneme sınırı ödeme adımındaki kupon girişini de kapsar (`PUT /checkout/delivery` 429 + `Retry-After`). BFF'ler User-Agent iletir; oturum listesi cihazları ayırt eder. RECEIVED iade hesap silmeyi engellemez (yalnız SUBMITTED/APPROVED). Stok habercisi `published_at` ileri tarihli ürünü bildirmez; olay yayın anına ertelenir. Açılış seeder'ları paneldeki rol değişikliklerini ezmez; açık parola sıfırlama denetim kaydı yazar ve oturumları kapatır. KVKK dökümü sipariş adres/fatura snapshot'larını ve checkout taslaklarını içerir; parola değişimi bekleyen sıfırlama bağlantılarını geçersiz kılar. Canonical ve sitemap aynı slug kodlamasını kullanır; sitemap üst kategorileri de içerir.
- **Ödeme iskeleti (N14 iç hazırlık, V23):** sağlayıcıdan bağımsız `PaymentGateway`; varsayılan `PAYMENT_PROVIDER=disabled` hiçbir ödeme almaz. `POST /api/v1/payments/webhooks/{provider}` imza doğrular, olayları `payment_provider_events` ile tekilleştirir (ham payload saklanmaz), tutar/para birimi uyuşmazlığını PAID yerine uzlaştırmaya gönderir. Demo sağlayıcı (`fake`) yalnız `ACCOUNT_PREVIEW_MODE=true` ve üretim profili yokken açılır; imza biçimi bize aittir, gerçek sağlayıcı formatı değildir. Yerel kurulum demo sağlayıcıyla uçtan uca sipariş tamamlayabilir; CI ve üretim `disabled`. Mağazada `/odeme/demo` ve yalnız backend PAID deyince "ödendi" gösteren `/odeme/sonuc`. Admin `/odeme-uzlastirma`: geç/uyuşmayan ödemeler, "Yeniden dene" ve notlu "Çözüldü", denetim kaydıyla.
- **Mağaza:** başlık aramasında otomatik tamamlama (mevcut `/api/v1/search/suggest`, ARIA combobox), "Son baktıkların" (yalnız slug'lar tarayıcıda; fiyat/stok her zaman API'den), ürün ve sepette teslimat/iade bilgi kutusu (yapılandırılmamış süre gösterilmez: `PRICING_DISPATCH_MIN/MAX_BUSINESS_DAYS`), sipariş detayında "Tekrar sipariş ver" (`POST /api/v1/cart/reorder/{orderKey}`, güncel fiyat/stok), paylaş/WhatsApp, rota düzeyinde `error.tsx` ve `global-error.tsx`. Ürün, arama, sepet ve Hesabım'da `loading.tsx` akış sırasında içeriğin gizli kopyasını DOM'da bırakıp Playwright seçicilerini kararsızlaştırdığı için kaldırıldı; sipariş detayı ve sipariş takibinde kalır.
- **Yönetim ve gözlemlenebilirlik:** `/katalog-sagligi` (fotoğrafsız, fiyatsız, kategorisiz, barkodsuz/çift barkod, stoksuz, açıklamasız, uzun ad; sayılar ürün listesi filtresiyle aynıdır). `/sistem-durumu`: iş kuyrukları, katalog senkronu, arama/bildirim/stok habercisi kuyrukları, süresi geçen rezervasyonlar ve ödeme uzlaştırma; DEAD kayıtları ADMIN denetimli yeniden kuyruğa alır. `/actuator/prometheus` yalnız `METRICS_TOKEN` ile (tanımsızsa 404). Üretim profilinde ECS JSON log; `X-Request-Id` BFF'den API loglarına taşınır; üç `Dockerfile.railway` HEALTHCHECK içerir. Tüm ortam değişkenleri ve canlı worker kontrol listesi: [ORTAM_DEGISKENLERI.md](../development/ORTAM_DEGISKENLERI.md).

Birleştirmede ürün sayfasında paylaş düğmesinin eski canonical yardımcısını kullanması tip kontrolünde yakalanıp düzeltildi.

Doğrulama: [PR #43](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/pull/43) CI'ında dokuz işin tamamı başarılı — commerce-api 195 Java/PostgreSQL testi (0 hata/atlama), admin 54, storefront 24 ve DB→API→mağaza 9 Playwright testi, kontrat, PostgreSQL kalıcılık, yerel kurulum, Windows başlatıcı ve canlı genel inceleme. Yerelde storefront/admin `tsc` ve `next build` temiz, storefront unit testleri Node 24 ile 29/29. İlk CI turunda iki test düzeltildi: admin ana pano artık sağlık kartlarını yüklediği için beklenen istek listesi güncellendi; canlı inceleme testi canlı site yeni sürüme geçene kadar eski arama kutusu rolünü de kabul eder. Gerçek ödeme sağlayıcısı, Netsis ve canlı deployment yok; yeni admin ekranları tarayıcıda elle denenmedi.

## 13 Ekim 2026 — SEO, personel yönetimi, stok habercisi ve hesap güvenliği

Kullanıcı isteğiyle dış servis bilgisi gerektirmeyen dört eksik iş paralel geliştirildi ve `main`'e alındı. N19 ve N20 kartlarının tam kabulü (N15–N18 bağlantıları, performans ölçümü) bu teslimle tamamlanmış sayılmaz.

- **N20 SEO (storefront):** `robots.ts`, `sitemap.ts`, kök metadata/başlık şablonu, ürün/kategori/fırsat `generateMetadata`, canonical (filtreli kategori URL'si sade kategoriye), Product/BreadcrumbList/Organization/WebSite JSON-LD. Puan/yorum üretilmez; fiyat ve stok gerçek katalog verisidir, B2B alanı kullanılmaz. Hesap, sepet, ödeme, sipariş takibi, arama, karşılaştırma ve `/api` her durumda indeks dışıdır. **Mağaza yayında olmadığı için indeksleme varsayılan kapalıdır:** yalnız `STOREFRONT_INDEXING=enabled` ve `STOREFRONT_SITE_URL` verilince açılır (`apps/storefront/.env.example`). Yeni salt okunur `GET /api/v1/catalog/sitemap` yalnız yayınlanmış ürün/kategori slug ve `updatedAt` döndürür.
- **N19 personel yönetimi ve denetim kaydı:** V20 (`display_name`, `must_change_password`, `version`). `/api/v1/admin/staff` (yalnız ADMIN): listeleme, oluşturma, rol/ad güncelleme (sürüm kontrolü), pasifleştirme/yeniden etkinleştirme, geçici parola ile sıfırlama. Kişi kendini pasifleştiremez, kendi ADMIN rolünü kaldıramaz; son aktif ADMIN satır kilidiyle korunur. Pasifleştirme ve sıfırlama oturumları hemen kapatır. Parola değiştirme zorunluyken backend yalnız `/me`, çıkış ve parola değişimine izin verir. `/api/v1/admin/audit-events` (ADMIN, MANAGEMENT) tüm `staff_audit_events` kaydını filtreler; parola/hash/token içeren alanlar çıktıdan atılır. Admin: `/personel`, `/personel/[staffId]`, `/denetim`, zorunlu parola değiştirme ekranı.
- **Stok habercisi ("Gelince haber ver"):** V21 `stock_alert_subscriptions` ve `stock_alert_events`. Yalnız doğrulanmış müşteri hesabı; hesap başına aktif abonelik sınırı ve hız sınırı. Stok 0'dan pozitife geçişi `catalog_skus`/`catalog_products` üzerindeki veritabanı trigger'larıyla aynı transaction'da kuyruğa yazılır, böylece ERP senkronu, admin düzenlemesi ve gelecekteki her yazıcı kapsanır. Worker (`STOCK_ALERT_WORKER_ENABLED`, varsayılan kapalı; canlıda açılmalı) SKIP LOCKED ile olayı alır, stok hâlâ satılabilir ise her aboneliğe tekrar güvenli tek bildirim (`STOCK_BACK_IN`) kuyruğa yazar. Ürün sayfasında düğme, Hesabım'da "Stok habercilerim". Misafir e-posta aboneliği (ayrı izin/çift onay gerekir) yapılmadı.
- **Hesap güvenliği ve KVKK:** V22 (`full_name`, `phone`, `version`, `deleted_at`, `DELETED` durumu, oturum cihaz özeti; IP saklanmaz). Parola değiştirme (diğer oturumları kapatır, bildirim gönderir), profil güncelleme, oturum listesi/kapatma, "Verilerimi indir" JSON dökümü (hash, token, iç not içermez) ve hesap silme. Ödemesi bekleyen/incelenen, teslim edilmemiş sipariş veya sonuçlanmamış iade varken silme reddedilir; aksi halde oturumlar, adresler, favoriler, sepet, stok habercileri ve bildirim kişisel verisi silinir, hesap anonimleşir. Sipariş, fatura ve adres snapshot'ları yasal saklama için değişmeden kalır; aynı e-posta yeniden kayıt olabilir. `POST /api/v1/pricing/quote` geçersiz kupon denemeleri istemci adresi ve hesap bazında sınırlandı (429 + `Retry-After`; `Retry-After` artık hesap 429 yanıtlarında da var). E-posta değiştirme yapılmadı.

Birleştirmede OpenAPI şemaları ve Hesabım panosu çakışmaları iki taraf korunarak çözüldü; hesap silme stok habercisi tablosunu ad tahmini yerine açık sorguyla temizler ve KVKK dökümüne abonelikleri ekler.

Doğrulama (yerel, JDK 27 + Docker Desktop): tüm commerce-api paketi 158 test, 0 hata/atlama; storefront ve admin `tsc --noEmit` ve `next build` temiz; OpenAPI generate/typecheck geçti; storefront unit testleri Node 24.21.0 ile 9/9 geçti. Yeni admin ve mağaza ekranları tarayıcıda/Playwright ile denenmedi; JSON-LD canlı API ile Rich Results aracında doğrulanmadı. Canlı deployment ve üretim migration yapılmadı.

## 13 Ekim 2026 — Repo incelemesi bulgularının düzeltilmesi

Kullanıcı isteğiyle repo üç bölümde (backend iş mantığı; güvenlik/migration/OpenAPI; ön yüz/BFF/altyapı) incelendi, bulgular kodda doğrulandı ve üç ayrı dalda düzeltilip `main`'e birleştirildi.

- Güvenlik: giriş hız sınırı artık istemcinin yazdığı `X-Forwarded-For` ile atlatılamaz. Başlık yalnız güvenilir proxy'den (`COMMERCE_TRUSTED_PROXIES`, varsayılan loopback/özel ağlar) gelirse dikkate alınır; BFF'ler yalnız en sağdaki adresi iletir. Müşteri ve personel girişine yalnız e-postaya bağlı ikinci sayaç eklendi (varsayılan 20/30). Kayıtsız e-postada da bcrypt çalışır; yanıt süresi hesap varlığını ele vermez.
- BFF: birden çok `Set-Cookie` ayrı ayrı iletilir; admin media hata yanıtları önbelleğe alınmaz; `next start` Railway `PORT` değişkenine uyar (admin yerelde 3001). Kullanılmayan `apps/storefront/start-railway.sh` kaldırıldı.
- Sipariş: `ReservationExpiryScheduledWorker` süresi dolan ödenmemiş siparişleri kapatır (`ORDER_RESERVATION_EXPIRY_WORKER_ENABLED`, varsayılan açık; SKIP LOCKED ile çok instance güvenli). İptal/süre dolumunda kupon kullanımı bir kez iade edilir (V19 `pricing_coupon_redemptions.released_at`). Paket kaydı yalnız `PAID` siparişe ve satır kilidiyle yapılır, aksi 409. `PAID` sipariş `PAYMENT_REVIEW`'a düşürülmez. Ödemede düşen stok arama outbox'ına yazılır.
- Worker'lar: durable job kilidi çalışma süresince yenilenir; sahiplik kaybı worker'ı çökertmez; deneme hakkı biten bayat işler DEAD olur. Tek bozuk ERP ürünü diğer ürünlerin senkronunu durdurmaz; hata kaydedilir, DELTA watermark ilerlemez. Bildirim `last_error` e-posta adreslerini maskeler. Elasticsearch kapalı/erişilemezken arama olayları deneme hakkı yakmadan bekletilir.
- OpenAPI: controller'larda olup sözleşmede olmayan 13 yol (19 operasyon) eklendi.
- Test: `NotificationOutboxIntegrationTests` JVM ile Postgres konteyneri arasındaki saat farkında kırılıyordu; zaman geri çekme payı 1 saniyeden 1 saate çıkarıldı.

Doğrulama: yerelde JDK 27 + Docker Desktop ile tüm commerce-api paketi 132 test, 0 hata/atlama; storefront/admin `tsc --noEmit` temiz; OpenAPI generate/typecheck geçti. GitHub Actions ve browser kabulü bu kayıtta iddia edilmez.

Açık kalan: ödemede yerelde düşülen stok, sipariş Netsis'e aktarılmadan gelen ERP stok senkronuyla ezilebilir (fazla satış riski). Doğru çözüm Netsis'te stoğu hangi belge tipinin düşürdüğüne bağlı olduğundan uydurulmadı; Netsis sipariş aktarımı kararıyla birlikte ele alınmalı. Kupon kodu denemesine hız sınırı ve gönderilmiş ama `sent` işaretlenemeyen bildirimin nadir tekrar gönderimi de açıktır. Canlı deployment ve üretim migration yapılmadı.

## 3 Ekim 2026 — Railway gerektirmeyen bilgisayar kurulumu

Kullanıcının "Railway olmadan bilgisayarda çalışacak hale getir" isteği için mağaza, yönetim paneli, API ve PostgreSQL'i açan `compose.local.yml`; Windows `baslat.cmd`/PowerShell ve macOS/Linux `baslat.sh` başlatıcıları eklendi. [Yerel kullanım](../development/YEREL_KULLANIM.md). Host Node/Java, bulut hesabı ve canlı parola gerektirmez. Sentetik ürünler bir kez yüklenir; tekrar açılışta değişiklikler korunur. Yerel rastgele parolalar Git/build dışında, veri PostgreSQL volume'undadır. Kayıp parola dosyasında mevcut volume korunarak durulur; uzak Docker context'i kabul edilmez.

Yerel media adresi tarayıcıda Docker DNS adına dönüşüyordu; aynı-origin BFF adresi ve sunucu API adresi önceliği düzeltildi. `platform_metadata` içinde transaction ile seed işareti kullanılır; yeni migration veya eski migration değişikliği yoktur. Yalnız yerel HTTP cookie/preview ayarları açılır; dış sağlayıcılar kapalıdır. Gerçek ödeme/Netsis/kargo/e-posta kabulü değildir. Canlı deployment yapılmaz.

Gerçek yerel browser kabulünde aynı tarayıcıdaki personel cookie'sinin müşteri kimliğini engellediği bulundu. Personel kimliği yalnız `/api/v1/admin` sınırında, müşteri kimliği diğer isteklerde doğrulanır; iki cookie aynı anda geçerli olsa da kimlikler/roller karışmaz. Dört PostgreSQL regresyon testi iki yönlü kimlik, yanlış hesap türü, eski cookie ve CSRF korumalı bağımsız çıkışı denetler. Browser kabulü iki oturumu hem başlangıçta hem container yeniden oluşturma sonrasında birlikte kontrol eder.

Doğrulanan kod `d0ce73feef77bd91a42d0366e58a1d5f607c5b9d`; [Platform CI 37150739742](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/37150739742) altı işte başarılı: 112 Java/PostgreSQL testi (0 hata/atlama), 54 panel, 20 mağaza ve 9 DB→API→browser testi; OpenAPI/typecheck/build ve PostgreSQL kalıcılık/restore geçti. [Local computer stack 37150739585](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/37150739585) iki işte başarılı: temiz Docker derlemesi, localhost sınırları, gerçek panel girişi, ürün/fotoğraf ekleme, müşteri/sepet ve iki oturumun birlikte çalışması; container'ları kaldırıp PowerShell ile yeniden oluşturunca verilerin, oturumların ve seed düzenlemelerinin korunması. Kayıp parola dosyasında mevcut volume korunarak duruş ve Windows PowerShell 5.1 parser kontrolü de geçti. Panel, mobil ürün ve yeniden açılan sepet ekran görüntüleri incelendi. Docker Desktop'ın her Windows/macOS sürümünde kurulum kabulü yapıldığı iddia edilmez.

Çalışma ortamında Docker bulunmadığından runtime kabulü GitHub Actions'ta alındı; yerelde Bash/YAML ve anlaşılır eksik-Docker hatası doğrulandı. İlk turlarda kategori testinde görünür combobox seçimi, sepet isteğinin onayını bekleme ve müşteri cookie'siyle personel endpoint'ine erişimde yeni 401 beklentisi düzeltildi. PR #42 doğrudan main'i hedefler; son kanıt commit'i yalnız iki belgeyi günceller. 3 Ekim son salt okunur kontrolde Railway admin/API/storefront kaynakları main, watchPatterns `/__manual_release_only__/**`: canlı deployment, üretim migration veya gerçek sağlayıcı işlemi yapılmadı.

## 3 Ekim 2026 — N30 katalog ve günlük operasyon paketi tamamlandı

Kullanıcının onayladığı beş geliştirmeden N29 ticaret uzlaştırması PR #23 ile tamamlanmıştı. PR #41 kalan paketi `ab0607a8accd129fe4162f7e2d0bd8ae11e5c26d` tabanında tamamlar: seçeneklerden manuel varyant oluşturma, önizlemeli Excel/CSV aktarımı, SQL yedeğinde yazım toleransı, bütün katalogda kategori/marka/özellik/fiyat filtreleri, ürün detayında seçili SKU ile alışveriş ve personele yetkisine göre günlük iş listesi. [Kullanım, veri sınırları ve kanıtlar](N30_KATALOG_VE_GUNLUK_ISLER.md).

Aktarım 1–200 satır/2 MB; personel sahipliği ve 30 dakika süre, tam transaction/rollback, sürüm kontrolü ve tekrar güvenli onay içerir. Yeni ürün taslaktır. SKU/barkod baştaki sıfırları korur. Netsis kaynakları, satış birimi, audit/outbox/cache ve backend rol/CSRF sınırları korunur. Yeni V17/V18 migration'ları eklenir; eski migration'lar değiştirilmez. Gerçek Netsis/ödeme/kargo/e-posta kabulü tamamlandı sayılmaz.

Doğrulanan kod `4ee7aabccbbb5c2118409988c06701347417d994`; [Platform CI 37109004725](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/37109004725) altı işte başarılı: 107 Java/PostgreSQL (0 hata/atlama), 54 panel, 20 mağaza ve 9 gerçek DB→API→browser testi. OpenAPI/typecheck/build, veritabanı kalıcılığı/restore geçti. 320/1440 px panel ve 390 px mağaza görüntüleri incelendi. İlk kontrollerde bulunan test modül yükleme/fixture/uyarı seçici sorunları, filtre erişilebilir adları ve dar ekran aktarım taşması giderildi.

3 Ekim Railway admin/API/storefront watchPatterns yeniden `/__manual_release_only__/**` olarak doğrulandı. Canlı deployment ve üretim migration yapılmadı. Son kanıt commit'i yalnız belgelerdir. Güncel kod `main` üzerinden alınır; paylaşılan geçmiş force-push ile değiştirilmez. Ambalaj dönüşümü, global barkod benzersizliği ve önizleme saklama temizliği bu pakette yeni davranış olarak uygulanmadı; ayrıntılar N30 belgesindedir.

## 2 Ekim 2026 — N29 eski ticaret dalının güncel kodla uzlaştırılması

Kullanıcı beş geliştirmeyi onayladı; ilk iş PR #23’te kalan ticaret düzeltmeleridir. Taban main `8ee6bc2835c06bd61ee005fca8c1d78f2890b724`, eski PR başı `692e26f3ae93680a7bb51215115c8ef1cdf3ef10`. Üç yönlü birleştirme ile kategori/ürün hedefli kampanyalar, fatura profili, N27/N28 ekranları ve CI korunur. Eski PR geçmişi korunarak main bu dala merge edilir; force-push yok.

Kuruş indirimi yalnız uygun satırlara en büyük kalan yöntemiyle dağıtılır; tekrarlı SKU reddedilir. Kupon anahtarı çakışması transaction’ı bozmaz. Rate-limit deneme ve blok kaydı iş transaction’ı rollback olsa da kalır. Sekmeler ortak CSRF bootstrap kullanır; kapasitesi dolu müşteri sepetine misafir sepeti birleştirilemediğinde iki sepet ve cookie korunur, kullanıcı bilgilendirilir. Adres içeriği/KDV değişiklikleri checkout onayını geçersiz kılar.

Mevcut ve geri alınan regresyonlara hedefli kupon kuruş dağılımı testi eklendi. Doğrulanan kod `3dc8bd3fd518bbfd35ac053897b9ea4a697350d8`; [Platform CI 36970072975](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36970072975) altı işte başarılı. Java/PostgreSQL 97 test (0 hata/atlama), panel 47, mağaza 20 ve DB→API→tarayıcı 8 test geçti. OpenAPI/typecheck/build ve kalıcılık/restore başarılı. Eşzamanlı iki sekmenin tek CSRF bootstrap ile iki sepet eklemesini koruduğu gerçek browser/API testinde doğrulandı. Son kanıt commit’i yalnız belgelerdir. Canlı deployment/üretim migration/gerçek sağlayıcı işlemi yok. Sonraki işler yeni seçenekli varyant, önizlemeli import, ürün bulma iyileştirmeleri ve günlük personel iş listesidir.

## 2 Ekim 2026 — N28 mevcut varyantların ayrı yönetimi

Kullanıcının serbest geliştirme talimatıyla N24 K1'in mevcut SKU yönetimi bölümü seçildi. Başlangıç PR #39 başı `e7a03eaa064b0808e2a126db3341c5fe57f74761`; main `dba7404733f78b1c4fbeec2ac29517aeeab040c4`. Kullanıcının dal karışıklığını çözme talimatıyla testleri geçen PR #39, geçmişi koruyan merge ile main’e alındı (`6b70745f4eb9068e54aa35920d8228eab1ad70c7`). `codex/sku-variant-management` doğrudan bu güncel main’den başlar ve main’i hedefler; iç içe PR yok. 45 uzak dal ve üç açık PR incelendi; eski #23/#24 çakışmaları veri kaybettiren reset/force-push ile kapatılmadı. Railway üç servisinde `/__manual_release_only__/**` yeniden doğrulandı. Canlı deployment yapılmaz.

Ürünler → Tüm varyantları yönet ile ayrı sayfa: tüm kayıtlarda SKU/barkod/varyant anahtarı arama, 25'li sayfalama, aktif/pasif filtre, seçenek/birim bilgisi ve seçilen manuel varyantı düzenleme/pasife alma. V16 yalnız kaynak ve sürüm alanları ile sürüm artırma trigger'ı ekler; mevcut SKU kimlikleri, fiyat/stok ve sipariş referansları korunur. Netsis ve belirsiz kaynaklar backend'de salt okunur; eski ilk-SKU düzenleme yolu da SKU sahipliğini denetler. Sipariş/ERP/eski editör yazımları eski varyant formunu geçersiz kılar. Audit, arama outbox'ı ve commit sonrası cache invalidation mevcut altyapıyı kullanır.

API sözleşmesi 0.16.0. PostgreSQL testleri; 320/1440 px panel senaryoları; gerçek DB→API→mağaza fiyat/cache/pasife alma testi eklendi. Doğrulanan kod `3df206f701d84ac974e858b0766c1f6ba0c8ae2d`; [Platform CI 36968844601](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36968844601) altı işte başarılı. Java/PostgreSQL 90 test (0 hata/atlama), panel 47, mağaza 20 ve gerçek DB→API→mağaza 7 tarayıcı testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore başarılı. 320/1440 px panel ekranları ve 390 px gerçek API mağaza ekranı incelendi; baştaki sıfırlar, fiyat yansıması ve çakışmada korunan düzenlemeler doğrulandı. İlk CI mobil uzun düğmede yatay taşma ve iki belirsiz test seçicisi yakaladı; CSS özgüllüğü ve seçiciler düzeltildi. Yirmi değişen dosyanın uzak Git blob SHA değeri yerel içerikle birebir doğrulandı. Son kanıt commit’i yalnız belgeleri değiştirir. Yerel Java/native kısıtı nedeniyle runtime kabulü GitHub Actions’ta alındı. PR #40 doğrudan main’i hedefler; test sonrası main’e birleştirilmesi canlı yayın anlamına gelmez. Bilgisayara kayıpsız çekme rehberi kök README’ye bağlandı; kullanıcının yerel hata çıktısı olmadığı için o hata yeniden üretildi iddiası yoktur. Ayrıntılar ve tamamlanmayan K1 kapsamı [N28](N28_VARYANT_YONETIMI.md).

## 1 Ekim 2026 — N27 vitrin bağlantısı doğrulaması

Kullanıcı geliştirmeye devam edilmesini, açık talimatı olmadan canlıya alınmamasını istedi. Başlangıç PR #39 `c16e0ac1bc7ac199cda6bcf64969794f24cf09ee`; main `dba7404733f78b1c4fbeec2ac29517aeeab040c4`. Önceki PR başının Platform CI 36704159257 sonucu başarılı olarak okundu.

Karşılama ve tanıtım kartlarının ürün/kategori/koleksiyon bağlantıları hem taslak kaydında hem mağazaya uygulama sırasında gerçek public görünürlük kurallarıyla doğrulanır. Katalog repository'si doğrudan okunur; eski cache sonucuyla yayın yapılmaz. Koleksiyon görünürlük SQL'i public endpoint ile ortaklaştırıldı. Geçersiz hedef 400 ve düzeltilebilir Türkçe mesaj döndürür; taslak, sürüm ve önceki yayın değişmez. Stoksuz ürün sayfası ve yedi gün içindeki görünür Yakında koleksiyonu geçerli hedeftir.

Beş Java/PostgreSQL regresyon testi ve 320/1440 px hata/düzeltme/tekrar deneme tarayıcı senaryoları eklendi. Doğrulanan kod `f2884ba3b2ec2d6047189de7ebd1ca0c991b9bc7`; [Platform CI 36833661305](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36833661305) altı işte başarılı. Java 80 test (13 EditorialMediaIntegrationTests; sıfır hata/atlama), admin 41, storefront 20 ve gerçek PostgreSQL→API→storefront 6 Playwright testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. 320/1440 px bağlantı hata ekranlarında mesaj, korunan form değerleri ve düğmeler görsel olarak incelendi; yatay taşma kontrolleri geçti. Sekiz yerel dosyanın Git blob SHA'sı uzak ağaçla birebir doğrulandı. Son kanıt commit'i yalnız dokümantasyonu günceller. Yerel Java denemesi `libjli.so` eksikliği nedeniyle çalışmadı; Java kabulü CI'da alınmıştır.

DB migration, gerçek sağlayıcı veya üretim verisi işlemi yoktur. Railway admin, commerce-api ve storefront kaynaklarının main dalını izlediği ve `watchPatterns=/__manual_release_only__/**` olduğu salt okunur kontrolle doğrulandı. Bu teslim mevcut geliştirme dalındadır; main birleştirme, deployment ve vitrin içeriğini canlıya uygulama yapılmaz. Sonraki hazır katalog işi N24 K1 varyant yönetimidir.

## 29 Eylül 2026 — N27 vitrin ve fotoğraf yönetimi

Kategori/vitrin taslak, önizleme, sürüm kontrollü yayın; toplu dosya→SKU/barkod eşleştirme, güvenli boş slota yükleme, kapak/sıra yönetimi eklendi. V15 veri koruyan migration; mevcut Netsis/fiyat/stok kuralları korunur. Kapsam ve sınırlar [N27_VITRIN_VE_FOTOGRAF_YONETIMI.md](N27_VITRIN_VE_FOTOGRAF_YONETIMI.md). CI kabulü 1 Ekim kaydında tamamlandı; canlı yayın kapalı.


## 29 Eylül 2026 — N26 doğal kategori görselleri

Başlangıç main `7ea919c36df19ef6b5b62623dbb0e493f6823cee`. 14 kategoriye ayrı fotoğraf üslubunda temsili görseller, sade ana sayfa, doğal alışveriş metinleri ve kategori başlıkları eklendi. Tekrarlanan SVG ürün çizimleri kaldırıldı; gerçek ürün fotoğrafları korunur, eksik/kırık fotoğraf açıkça belirtilir. Kaynak/promptlar ve kullanım sınırları [N26_DOGAL_GORSEL_DIL.md](N26_DOGAL_GORSEL_DIL.md). Yeni DB/API/deployment yok. Doğrulanan kod SHA `d21f1afa86ada037ff7f5a82eed185c9b4751ff7`; [Platform CI 36567273352](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36567273352) altı iş başarılı. Java API 67 test (sıfır hata/atlama), admin 35, storefront 20 ve gerçek PostgreSQL→API→storefront 5 Playwright testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. 320/390/1440 px ana sayfada 14 ayrı görselin yüklenmesi, kategori bağlantıları ve taşma kontrolleri geçti. 320/1440 px ana sayfa ve 320 px kategori ekranları görsel olarak incelendi; ekranlar UI kodu aynı olan ilk CI turundan (36566827107) alındı. İlk turdaki 390 px testinde Next.js'in sakladığı eski route DOM'u nedeniyle yinelenen seçici oluştu; seçici görünür main alanıyla sınırlandı, son tur başarılı. Son kanıt commit'i yalnız dokümantasyondur; test edilen uygulama kodu korunur. Yeni migration veya dış sağlayıcı işlemi yok. Railway üç uygulama servisinin `watchPatterns` değeri `/__manual_release_only__/**`; deployment kimlikleri korunarak PR #38 main'e alınır, canlı yayın açılmaz.


## 29 Eylül 2026 — N25 tarihli koleksiyonlar ve ürün karşılaştırma

Haftanın fırsatları/Yakında liste ve detayları, mevcut kampanya kapsamına göre public ürünler, otomatik süre/yayın/kupon görünürlüğü eklendi. Aynı kategoride 2–4 ürün karşılaştırması; varyant, gerçek özellik, fiyat/stok yenileme, yalnız farklar, kalıcı seçim ve çıkarma eklendi. Yönetim paneli Türkiye saati ve koleksiyon görünürlüğünü gösterir; ad/SKU/barkod araması 500 başlangıç sınırının dışına erişir. OpenAPI 0.14.0 ve N24/N25 yol haritaları güncellendi. Yeni migration veya gerçek sağlayıcı işlemi yok. Doğrulanan kod SHA `44c99683512b9773999b70b0548416e6b2c8051a`; [Platform CI 36529802619](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36529802619) altı iş başarılı. Java API 67 test (sıfır hata/atlama), admin 35, storefront 20 ve gerçek PostgreSQL→API→storefront 5 Playwright testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. İlk turda select alanlarının erişilebilir adlarıyla test seçicileri uyuşmadı; varyant alanının adı ve test seçicileri düzeltildi. 320/1440 px karşılaştırma/koleksiyon, 320/1440 px admin ve 390 px gerçek DB karşılaştırma ekranları incelendi. Son kanıt commit'i yalnız dokümantasyondur; test edilen kod korunur. PR #37 main'e alınır. Railway uygulama watchPatterns duraklatması ve önceki deployment kimlikleri korunur; canlı yayın açılmaz.


## 28 Eylül 2026 — katalog kodları ve rakip karşılaştırması

Başlangıç main `f956cdeae88ccefafa04ca871aec12484bd9979e`. Trendyol, Hepsiburada, A101, ikas ve Shopify birincil kaynakları karşılaştırıldı. Mevcut SKU/barkod formu korundu; tüm katalogda SKU/barkod araması, sayfalama, veri kalite filtreleri, kod inceleme ve filtreli CSV/XLSX eklendi. Barcode uzunluk/kontrol karakteri doğrulaması ve güvenli 409 katalog yazım hataları; Netsis alan koruması sürer. Export aynı DB snapshot'ında en fazla 5000 ürün; sınır aşılırsa eksik dosya yok. Ayrıntılı kalan işler ve kabul ölçütleri [N24_KATALOG_VE_RAKIP_YOL_HARITASI.md](N24_KATALOG_VE_RAKIP_YOL_HARITASI.md). Migration veya production işlemi yok. Doğrulanan kod SHA `9faa34773b5346bcf1b7514479f9bd3a12b166ec`; [Platform CI 36489681285](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36489681285) altı iş başarılı. Java API 63 test (sıfır hata/atlama), admin 33, storefront 17 ve gerçek DB→API→storefront 4 Playwright testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. İlk turdaki Next.js route announcer ile çakışan iki test seçicisi düzeltildi. 320/1440 px katalog ekran görüntüleri görsel olarak incelendi (UI kodu aynı olan `76bbd51` turu); sonraki commit yalnız test seçicilerini değiştirdi. İndirilen XLSX/CSV dosyaları tarayıcı testinde yeniden okunarak kodların sıfırları, hücre türü, formül metni ve 5000 üstü hata davranışı doğrulandı. Yerel değiştirilmiş 16 dosyanın Git blob hash'i test edilen uzak ağaçla eşleşti. Son kanıt commit'i yalnız belgedir. PR #36 main'e alınır. Railway üç uygulama servisinin `watchPatterns` değeri `/__manual_release_only__/**`; 27 Eylül deployment kimlikleri değişmedi. Canlı yayın kapalı kalır.

## 28 Eylül 2026 — sipariş operasyonu ve iade talepleri

Başlangıç main `107e43a7aece62ce5a69d19c86bc392ec9e21d37`. Sipariş arama/sayfalama, ayrı detay, sorumlu personel ve iç notlar; müşteri iade talebi ve personel inceleme/ürün kabul ekranları eklendi. V14 additive migration; miktar kilidi, idempotency ve sürüm kontrolü backend'de. Para iadesi/stok geri girişi/gerçek sağlayıcı işlemleri kapalı. Ayrıntılar [N17_IADE_VE_SIPARIS_OPERASYONU.md](N17_IADE_VE_SIPARIS_OPERASYONU.md). Doğrulama 29 Eylül 2026: kod SHA `1413f5102f1becd9a27fd5ecfbe05bcae3ded01a`, [Platform CI 36457698100](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36457698100) altı iş başarılı. Java API 59 test (sıfır hata/atlama), admin 29, storefront 17 ve gerçek DB→API→storefront 4 tarayıcı testi geçti. İlk turdaki iç not test seçicisi ve iade nedeni seçiminin erişilebilir adı düzeltildi. Mobil sipariş detayı, masaüstü iade kararı ve mobil müşteri talep ekranları görsel olarak incelendi; 320/1440 px taşma kontrolleri geçti. Son kanıt commit’i yalnız bu belgeyi değiştirir. N17 gerçek refund kabulü tamamlanmış sayılmaz. PR #35 main’e alınır; deployment tetikleyicileri duraklatılmış ve canlı yayın kapalı kalır.

## 28 Eylül 2026 — sağlayıcıdan bağımsız fatura hazırlığı

Başlangıç `44f8ce622d4aa05cb37f63a99ca8c5b9f46cd193`; kullanıcı gerçek bağlantı gerektirmeyen işleri tamamlama yetkisi verdi. Checkout bireysel/kurumsal fatura bilgileri, backend doğrulaması, taslak/sipariş snapshot'ı, ödeme sonrası idempotent hazırlık ve audit, müşterinin siparişindeki fatura durumu ve ayrı `/faturalar` yönetim sayfası eklendi. Yönetim ADMIN/MANAGEMENT ve CSRF ile korunur; sağlayıcı bağlantısı/fatura kesme/belge indirme kapalıdır. V13 mevcut veriyi korur, eski siparişe fatura bilgisi uydurmaz. Gerçek entegrasyon ve sonraki kabul işleri [N15_FATURA_HAZIRLIGI.md](N15_FATURA_HAZIRLIGI.md) içinde.

Doğrulama: API/DB entegrasyon ve birim testleri, 320/1440 px browser senaryoları, mevcut DB→API→checkout kurumsal veri doğrulaması eklendi. Kod SHA `3356eb1ffbd1d3ea81829ad24fea2b5f9dcc2da9`, [Platform CI 36413336865](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36413336865): altı iş başarılı. Java API 56 test (hata/atlama yok), admin 26, storefront 15 ve DB→API→storefront 4 Playwright testi geçti; typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore kontrolleri başarılı. İlk turda yeni migration numarası çakışması V13 ile, admin testindeki belirsiz alert seçicisi kapsam daraltılarak düzeltildi. 320/1440 px fatura formu ve yönetim sayfası ekran görüntüleri incelendi. Gerçek provider veya production DB kullanılmadı. Son kanıt commit'i yalnız dokümantasyondur; test edilen kod aynı kalır. Kullanıcının sonraki açık talimatı PR #34 içindeki tüm çalışmayı main'e almaktır; canlıyı açma yetkisi verilmedi. Önceki main'e birleştirmeme notları bu yeni talimatla geçersizdir; yayın kapalı kalır.

## 28 Eylül 2026 — gerçek Excel ve PDF dışa aktarma

Kullanıcı talebi: CSV yanında gerçek XLSX ve PDF ekle. Başlangıç `e70f229c1d360ab43b1e6ffab81500596d6737aa`; çalışma mevcut draft PR #34'te, yayın kapalı.

Özet, satış tahmini ve stok/talep sayfalarında CSV / Excel / PDF düğmeleri ortak indirme bileşenine bağlandı. ExcelJS 4.4.0 ve pdfmake 0.3.11 sabitlendi; ağır üretim kodları yalnız ilgili düğmeye basılınca yüklenir. PDF Roboto fontlarını paket içinden yükler; rapor verileri veya font isteği harici servise gönderilmez. Excel hücreleri sayısal/metinsel türlerini, SKU baştaki sıfırlarını ve boş tahminleri korur; saldırgan metin formül/hyperlink nesnesine dönüştürülmez. XLSX'te başlık, kapsam, İstanbul saatli indirme zamanı, dondurulmuş başlıklar, filtre ve marka renkleri vardır.

PDF gerçek indirilebilir dosyadır; özet ve satış raporları okunabilir gösterge/değer düzeni, stok/talep yatay A4 tablo kullanır. Türkçe fontlar gömülür, tablo başlıkları sonraki sayfalarda tekrarlanır; sayfa numarası ve kapsam açıklaması bulunur. Uzun metinler sarılır, çok sayfalı tablo satırları korunur. Hazırlanırken düğmeler kilitlenir; hata tekrar denenebilir. Sayfadan ayrılma/oturum kapatma sırasında henüz bitmemiş indirme iptal edilir.

Kapsam değişmedi: mevcut yetkili API yanıtı; stok/talep en fazla 200 SKU, tüm katalog/geçmiş değil. Yeni backend endpoint, migration veya gerçek veri işlemi yoktur. Native Excel uygulamasında manuel açma yapılmadı; CI indirilen XLSX'i yeniden okuyup hücre türlerini/değerlerini, PDF'yi bağımsız PDF.js ile okuyup Türkçe metin/sayfalama içeriklerini doğrular. Yerel TypeScript 7 kontrolü ortamın /proc/self/exe kısıtı nedeniyle çalışamadı; GitHub CI typecheck/build başarılı; bu ortam kısıtı CI’da yaşanmadı.

Doğrulama: dosya indirme/parsing, 320/1440 px, formül metni, sıfır/null/SKU, 200 satır/uzun ürün adı, çok sayfalı PDF ve boş rapor senaryoları eklendi. Kod SHA `6b3fa812b1d5dd811a24eb8088394a8c09a9400f`, [Platform CI 36408769266](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36408769266): admin typecheck/build ve 23 Playwright testi geçti. İlk turda PDF.js 6 temizleme API değişikliği nedeniyle oluşan test hatası düzeltildi; PDF dar sütun başlıkları görsel inceleme sonrası kısaltıldı. Gerçek browser indirmeleri yeniden okundu; PDF.js tüm sayfaların başlık/numaralarını ve son kaydı doğruladı. XLSX dosyaları ayrıca bağımsız openpyxl okuyucusuyla kontrol edildi. Özet/satış PDF’leri, 11 sayfalık 200 SKU raporunun ilk/son sayfaları ve 320 px mobil indirme düğmeleri görsel olarak incelendi. Native Excel masaüstü uygulamasında manuel doğrulama yapılmadı. Altı CI işinin tamamı başarılı: admin, storefront, contract, commerce-api, catalog-integration ve postgres-persistence. Son commit yalnız dokümantasyon kanıtıdır; test edilen kod aynı kalır. Main ve deployment değiştirilmedi, PR #34 draft olarak korundu.

## 28 Eylül 2026 — analiz verilerini CSV dışa aktarma

Kullanıcı talebi: analiz panelinde dışa aktarmayı tamamla; canlı yayın kapalı kalacak. Başlangıç `10f6856856105c59153b6492010263dbd891c475`, mevcut draft PR #34.

Özet, satış tahmini ve stok/talep sayfalarına CSV indir düğmesi eklendi. İndirme yalnız oturum ve mevcut sayfa yetkileri üzerinden yüklenmiş API verisini kullanır; yeni endpoint, DB sorgusu veya finansal hesap eklenmedi. CSV UTF-8 BOM, noktalı virgül, virgüllü ondalık ve CRLF kullanır; Türkçe başlıklar, TRY birimi, tırnak/satır sonu kaçışları ve metin hücreleri için formül enjeksiyonu önlemi vardır. Hesaplanamayan tahminler boş, gerçek sıfırlar 0 kalır. Dosya adına UTC indirme zamanı eklenir.

Kapsam: özet API'nin 7/30 günlük göstergeleri; satış API'nin mevcut örnek/tahmin/yöntem/açıklama alanları; stok/talep ekranda yüklenen en fazla 200 SKU. Tüm geçmiş veya tüm katalog ihracı değildir. Boş stok raporu yalnız sütun başlıklarını indirir. CSV native XLSX değildir; Excel SKU gibi kodları otomatik sayıya çevirebilir, baştaki sıfırlar önemliyse Veri → Metinden/CSV içe aktarımında SKU sütununu Metin seçin. Tutarlar ödenmiş sipariş toplamlarıdır, net kâr değildir. Risk/veri kalitesi API kodları korunur.

Doğrulama: indirilen gerçek dosyanın BOM, Türkçe karakter, ondalık, tırnak/satır sonu, null/sıfır/negatif sayı ve saldırgan metin içeriğini kontrol eden Playwright testleri; 320/1440 px ekran taşması ve görüntüleri; 200 satır sınırı, boş sonuç, yetki ve API hata durumu kontrolleri eklendi. Kod SHA `8ccadba93d75505bcf0a3652729593643013c37c`, [Platform CI 36406105945](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36406105945): admin typecheck/build ve 19 Playwright testi başarılı (5 yeni dışa aktarma senaryosu). Mobil satış tahmini ve masaüstü stok/talep ekran görüntüleri incelendi; CSV düğmeleri ve kapsam açıklamaları görünür. Node ile bağımsız CSV serileştirme ve git diff kontrolleri de geçti. Platform CI altı işin tamamında başarılı: admin, storefront, contract, commerce-api, catalog-integration ve postgres-persistence. Son kanıt commit’i yalnız README/ILERLEME günceller; test edilen kod aynı kalır.

Migration/DB/EXT etkisi: yok; testler izole API yanıtları kullanır. Production veya gerçek Excel masaüstü uygulaması çalıştırılmadı. Main ve deployment değiştirilmedi; PR #34 draft olarak korundu.

## 28 Eylül 2026 — yönetim panelinin ayrı sayfalara bölünmesi

Kullanıcı talebi: tek uzun yönetim ekranını sayfalara ayır. Yayın kapalı kalacak; çalışma mevcut draft PR #34 üzerinde, başlangıç `8a58d882b12f7ee5908cc28ed0068a3d4de1e71a`.

Sekiz bölüm artık gerçek URL'lerde: özet, ürünler, kampanyalar, üyeler, siparişler, bildirimler, satış tahmini ve stok/talep. Üye detayı `/uyeler/[accountId]` adresinde. Ortak layout oturumu korur; masaüstü sol menü ve mobil açılır menü aktif sayfayı belirtir. Ana sayfa yalnız özet ve izinli kısayolları gösterir. Her bölüm kendi verisini yükler; yeni özet, üye, sipariş, bildirim ve tahmin okuma istekleri route değişiminde iptal edilir. Login sonrası doğrudan açılan sayfa korunur; 401 oturumu temizler. Rol menüsü + sayfa guard'ı ekranda yetkisiz veri bileşenini mount etmez; backend yetki sınırı değişmedi.

Tek sayfalık AdminDashboard kaldırıldı. Mevcut ürün/medya/kampanya formları ve bildirim retry davranışı korundu. Liste boş durumları, yükleme/hata/tekrar deneme ve route başlıkları eklendi. Migration veya production ayarı değişmedi.

Doğrulama: kod SHA `726584db2163b961fdcfa4a5953f3cd401a802e3`, [Platform CI 36389561482](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36389561482): altı işin tamamı başarılı (admin, storefront, contract, commerce-api, catalog-integration, postgres-persistence). Admin typecheck/build ve 14 Playwright testi geçti. 320/390/1440 px route ayrımı, aktif menü, role göre görünürlük/doğrudan URL engeli, deep link/login, oturumun sayfalar arasında korunması, yenileme, geri/ileri, üye detayı, 401/çıkış, hata tekrar denemesi ve bildirim retry doğrulandı. Ürün/kampanya formları 320 px'te açıldı; sayfa taşma kontrolleri geçti. Sipariş, üye detayı, özet, kampanya ve mobil ürün ekran görüntüleri incelendi. Yerel diff, CSS sınırları ve relative import kontrolü geçti.

Testler izole yanıtlarla çalışır; gerçek production personel işlemi değildir. Bekleyen kod hatası yok. PR #34 draft olarak bırakıldı; main, canlı bakım modu ve deployment ayarları değiştirilmedi. Son kanıt commit'i yalnız dokümantasyonu günceller.

## 28 Eylül 2026 — şirket markası ve veritabanı kalıcılığı incelemesi

Kullanıcının 28 Eylül talimatı: canlı kapalı kalacak; bu teslim ayrı PR olarak bırakılacak, main birleştirme ve deployment yapılmayacak.

Başlangıç main: `f4afd495dcdf2ef4357b6e10722e672b41d0e3a0`. Kullanıcının verdiği logo orijinal baytlarıyla ortak BrandLogo'ya alındı. Storefront, hesap/checkout ve admin mavi–mor token'lara geçirildi; başarı/hata durum renkleri korunur. Admin aynı UI paketini tüketir; Docker build/runtime kopyaları buna göre düzenlendi. Kontrast testi artık uygulanan CSS değerlerini okur.

PostgreSQL 18 yerel mount hatası düzeltildi; yeni volume adı mevcut veriyi otomatik taşımaz. Dev portları localhost'a sınırlandı. Mevcut volume'lar için güvenli geçiş açıklaması ve [N21 production kabul runbook'u](N21_CANLI_VERITABANI.md) eklendi. CI'ya izole PostgreSQL kalıcılık/restore provası eklendi. Flyway migration'ları değiştirilmedi.

Doğrulama: [PR #34](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/pull/34), kod SHA `a52988cf6bec49b40350eba4ad8109e253146bac`, [Platform CI 36352664576](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36352664576) altı işin tamamı başarılı: storefront, admin, contract, commerce-api, catalog-integration ve postgres-persistence. İlk turda bulunan admin React peer/type çözümleme hatası storefront ile aynı preserveSymlinks ayarıyla düzeltildi. Görsel incelemede görülen teknik sepet hata kodu kullanıcıya anlaşılır genel metne dönüştürüldü.

UI kanıtı: storefront ve panel için 320/390/1440 px Playwright; desktop ana sayfa, mobil ürün ve arama ile panel ekran görüntüleri incelendi. Yatay taşma kontrolleri geçti. Panel senaryoları izole SUPPORT test yanıtlarıyla çalışır; gerçek personel girişi kanıtı değildir. Storefront fixture önizlemesinde backend olmadığı için sepet uyarısı beklenir; DB→API→storefront sepet/checkout akışı ayrı catalog-integration işinde başarılıdır. Kontrast beyaz üzerinde brand-900 12,14:1; brand-700 7,57:1; accent-700 7,19:1; muted 4,97:1. Kaynak logo bayt eşitliği, JSON, bash sözdizimi ve git diff kontrolleri geçti.

DB kanıtı: disposable CI projesinde kayıt/tutar container replacement sonrası korundu; custom-format pg_dump ayrı DB'ye pg_restore ile yüklendi ve kayıt/tutar eşleşti. Bu çalışma alanında Docker bulunmadığından prova CI'da çalıştı. Canlı DB/provider ayarlarına erişim veya gerçek veri restore'u yapılmadı. N21/N22 tamamlandı sayılmaz; sonraki kapı gerçek staging restore + migration + Netsis/ödeme kabulüdür. Main ve yayın ayarları değiştirilmedi; PR bilinçli olarak draft ve birleştirilmemiş bırakıldı.

## 27 Eylül 2026 — B2C repo temizliği

Kullanıcı talimatı: eski B2B/cari özelliklerini kaldır ve main'i mevcut tek satıcılı mağaza hedefine uygun hale getir. Laravel/Livewire uygulaması, cari modeller/ekranlar, eski migration/seed/testler, PHP Dockerfile/CI, Vite bağımlılıkları, eski statik dosyalar ve T görev arşivi kaldırıldı. Kullanılmayan eski URL yönlendirmeleri kaldırıldı. Kök komutlar, ortam örnekleri, kurulum/dağıtım rehberi ve aktif geliştirme talimatları güncellendi.

Java Flyway migration'ları, yeni müşteri hesabı, ürün, sepet, sipariş, ödeme, personel paneli ve Netsis sınırları korunur. Kamuya açık API'de özel fiyat alanı sızıntısını önleyen testler korunur. Canlı veritabanı/sunucu işlemi yoktur; eski kod Git geçmişindedir.

Doğrulama: bu temizliğin PR'ındaki Platform CI sonucu esas alınır. Aşağıdaki eski tarihli kayıtlar teslim tarihçesidir; kaldırılmış dosyaları koruma veya geri getirme talimatı değildir.

Güncelleme: 25 Eylül 2026.

## Doğrulanmış başlangıç

N00 başlamadan doğrulanan main: `ed606a148135554bb738df63f8e7359ebd1bb3fb`. İnceleme anında açık PR yoktu. Repository Laravel/Livewire uygulaması, PHP storefront projection/sync çekirdeği, PHP CI ve demo Dockerfile içeriyor. Yeni React/Next.js ve Java/Spring Boot uygulaması bu plan commit'inde uygulanmadı.

Eski temel çalışma main'e alınmıştır; arşivdeki “T00 INCELEMEDE” kaydı tarihsel ve eskimiştir. PHP testlerinin başarılı olması yeni Java/React görevlerinin tamamlandığı anlamına gelmez. Arşivdeki T00–T19 aktif görev değildir.

## Durumlar

- HAZIR: başlanabilir.
- BEKLIYOR: önceki görev tamamlanmalı.
- CALISILIYOR: aktif uygulama.
- DIS_BAGIMLILIK: yalnız gerçek dış servis/işletme bilgisi bekleyen bölüm.
- INCELEMEDE: uygulama var, gerekli inceleme/temel dala geçiş sürüyor.
- TAMAMLANDI: kod ve kabul kanıtı temel dalda mevcut.
- KISMEN: dış bilgi gerektirmeyen bölüm temel dalda; kalan kabul ölçütü dış servise veya sonraki işe bağlı (ayrıntı ilgili kayıtta).

## Görevler

| ID | Öncelik | Görev | Bağımlılık | Durum |
|---|---|---|---|---|
| N00 | P0 | Mevcut durumu kaydet ve yeni çalışma alanını hazırla | — | TAMAMLANDI |
| N01 | P0 | React/Next.js ön yüz ve Java/Spring Boot temelini kur | N00 | TAMAMLANDI |
| N02 | P0 | 29 Harf tasarım sistemini oluştur | N01 | TAMAMLANDI |
| N03 | P0 | Ana sayfa, kategori ve ürün detay önizlemesini bitir | N02 | TAMAMLANDI |
| N04 | P0 | Katalog ve görsel veri modelini kur | N01 | TAMAMLANDI |
| N05 | P0 | Netsis sözleşmesi ve dayanıklı senkronizasyon çekirdeği | N04 | TAMAMLANDI |
| N06 | P0 | Gerçek Netsis katalog bağlantısını doğrula | N05 | DIS_BAGIMLILIK |
| N07 | P0 | Mağazayı gerçek katalog API'sine bağla | N03, N04 | TAMAMLANDI |
| N08 | P0 | Elasticsearch arama ve filtreleri | N05, N07 | TAMAMLANDI |
| N09 | P0 | Müşteri hesabı, adres ve favoriler | N01 | TAMAMLANDI |
| N10 | P0 | Para, KDV, indirim ve kargo hesaplama çekirdeği | N04 | TAMAMLANDI |
| N11 | P0 | Misafir ve kullanıcı sepeti | N07, N09, N10 | TAMAMLANDI |
| N12 | P0 | Checkout ekranları | N11 | TAMAMLANDI |
| N13 | P0 | Sipariş, stok rezervasyonu ve ödeme domain modeli | N10, N11 | TAMAMLANDI |
| N14 | P0 | Gerçek ödeme sağlayıcısı ve 3D Secure | N12, N13 | KISMEN — sağlayıcıdan bağımsız iskelet, imzalı webhook ve demo sağlayıcı var; gerçek sağlayıcı/3DS DIS_BAGIMLILIK |
| N15 | P0 | Netsis sipariş aktarımı ve fatura bağlantısı | N06, N13 | KISMEN — ERP aktarım kuyruğu, e-fatura belge portu/kuyruğu, admin kesme/indirme/düzeltme ve fatura hazırlığı var; gerçek Netsis/entegratör adapter'ı DIS_BAGIMLILIK (N06) |
| N16 | P0 | Hesabım, sipariş geçmişi ve kargo | N09, N13 | KISMEN — sipariş geçmişi, iptal, depo, barkod etiketi, kargo portu/etiket/takip webhook iskeleti ve müşteri takip zaman çizelgesi var; gerçek taşıyıcı adapter'ı DIS_BAGIMLILIK |
| N17 | P0 | Satır bazlı iade ve geri ödeme | N14, N16 | KISMEN — iade talebi, fiziksel kabul, iade tutarı hesabı, idempotent iade iskeleti ve onay akışı var; gerçek sağlayıcı iadesi ve Netsis stok/alacak kaydı DIS_BAGIMLILIK |
| N18 | P0 | Bildirimler ve kalıcı arka plan işleri | N09, N13 | KISMEN — outbox, retry, dead-letter, MailSender portu ve hata sınıflandırması, belirsiz teslim kararı, geliştirme posta kutusu var; gerçek e-posta sağlayıcısı EXT testi yok |
| N19 | P0 | 29 Harf yönetim paneli | N02, N04, N09, N13 | KISMEN — roller, personel, denetim, katalog, sipariş, depo, iade, uzlaştırma, ERP aktarımı, destek, soru-cevap ve sağlık ekranları var; gerçek dış servis bağlantıları eksik |
| N20 | P0 | SEO, performans ve erişilebilirlik | N07, N08, N12, N16 | KISMEN — SEO, axe taraması, laboratuvar LCP/CLS ölçümü ve ana sayfa LCP iyileştirmesi var; saha INP ve CDN yok |
| N21 | P0 | Veri geçişi, yedekleme ve yayın operasyonu | N06, N14, N15, N17, N18, N19 | KISMEN — runbook, restore provası, metrik/log/healthcheck var; alarm kuralları ve staging yok |
| N22 | P0 | Uçtan uca satış açılışı | N06, N08, N14, N15, N16, N17, N18, N19, N20, N21 | BEKLIYOR |
| N23 | P1 | Satış sonrası büyüme | N22 | BEKLIYOR |

## Öncelikli yürüyüş

N00 → N01 → N02 → N03: ilk görünür teslim ana sayfa, kategori, ürün detay ve mobil önizlemedir. Sonra N04–N08 katalog ve entegrasyon; N09–N14 müşteri, sepet ve ödeme; N15–N22 operasyon ve yayın. Bağımsız kartlara bağımlılıkları hazır olduğunda geçilebilir. Netsis hesabı beklemek N02/N03'ü durdurmaz.

## Dış girdiler

N06: Netsis sürümü, erişim yöntemi, test ortamı, firma/şube/depo, B2C fiyat listesi ve KDV semantiği. N14/N17: ödeme sağlayıcısı ve sandbox hesabı. N15: belge tipi, müşteri/fatura eşlemesi. N16/N22: kargo/iade operasyon kuralları. N18: e-posta sağlayıcısı ve kontrollü test alıcısı. N21/N22: barındırma/domain, production secret ve işletme metinleri. N02: repodaki logo uygun değilse yetkili marka varlığı. Gizli değerler bu belgeye yazılmaz.

## Son görev kayıtları

```text
Görev / durum: N00 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: ed606a148135554bb738df63f8e7359ebd1bb3fb / e1aaaafd333c4b1097831e1899f1f4d691ec1c00 / #2
Değişen dosyalar: docs/gpt-5.6/ADR-0001-YENI-UYGULAMA-CALISMA-ALANI.md; apps/storefront/README.md; apps/admin/README.md; packages/ui/README.md; services/commerce-api/README.md; contracts/openapi/README.md; infra/README.md; bu ilerleme kaydı.
Karşılanan kabul ölçütleri: Güncel main, açık PR, legacy Dockerfile/CI/package.json ve mevcut logo incelendi; yeni dizin sorumlulukları, sürüm tabanı ve geliştirme komut planı ADR ile kaydedildi; mevcut Laravel uygulaması ve demo dağıtım dosyaları değiştirilmedi.
Çalıştırılan komutlar ve sonuç: GitHub main..branch karşılaştırması yalnız yeni çalışma alanı ve ilerleme dosyalarını gösterdi; legacy CI run #10 başarıyla tamamlandı. Runtime build/test komutları N00'da çalıştırılmadı çünkü uygulama scaffold'u N01 kapsamındadır.
UI / API / DB / EXT kanıtı: N00 runtime değiştirmedi; bu nedenle UI/API/DB/EXT kabul testi yok. Repository/diff ve konfigürasyon incelemesi kanıttır.
Yapılmayan kontroller ve nedeni: Next.js/Spring Boot build, health endpoint, migration ve Testcontainers kontrolleri N01'de gerçek scaffold oluşturulduktan sonra çalıştırılacak.
Migration / geri dönüş etkisi: Yok; migration veya mevcut runtime dosyası değişmedi. Branch kaldırılırsa yalnız yeni çalışma alanı belgeleri kalkar.
Kalan dış bağımlılık: N00 için yok. public/dist/img/logo.svg “AVM B2B” metni taşıdığı için B2C marka uygunluğu N02'de görsel olarak doğrulanacak.
Sıradaki hazır görev: N01 CALISILIYOR.
```


```text
Görev / durum: N01 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: e1aaaafd333c4b1097831e1899f1f4d691ec1c00 / 495a440270174e89685809f8a2b755478a69f97b / #3
Değişen dosyalar: apps/storefront ve apps/admin Next.js App Router temeli ve lockfile'ları; services/commerce-api Spring Boot API, Flyway migration, Testcontainers testi ve Maven Wrapper; contracts/openapi OpenAPI 3.1 sözleşmesi, tip üretimi ve lockfile; infra/compose.dev.yml; .github/workflows/platform-ci.yml; çalışma alanı README'leri.
Karşılanan kabul ölçütleri: Node.js 24.21.0, Next.js 16.3.6, React 19.3.0, JDK 25 ve Spring Boot 4.1.1 sabitlendi; üç Node çalışma alanı package-lock ile deterministik npm ci kullanıyor; Maven Wrapper 3.3.4 / Maven 3.9.16 sabitlendi; storefront ve admin temiz CI ortamında build/typecheck oluyor; PostgreSQL 18.6 + Flyway ayrı B2C veri temeli kuruldu; commerce API health endpoint'i gerçek proses üzerinde doğrulandı; OpenAPI tip üretimi ve typed client temeli çalışıyor; legacy PHP CI yeni platform CI'dan ayrı kaldı.
Çalıştırılan komutlar ve sonuç: Platform CI run #7 (36106203130) başarılı — storefront npm ci/typecheck/build, admin npm ci/typecheck/build, contract npm ci/generate/typecheck, commerce-api Maven Wrapper verify + PostgreSQL Testcontainers + actuator health smoke. Legacy CI run #18 (36106203142) de başarılı.
UI / API / DB / EXT kanıtı: Storefront ve admin production build'i başarılı. Spring Boot /actuator/health gerçek proses smoke testinde UP döndü. Testcontainers PostgreSQL üzerinde Flyway V1 uygulanıp platform_metadata/schema_generation satırı doğrulandı. OpenAPI şemasından TypeScript tipleri üretilip istemci typecheck edildi. N01 dış servis EXT gerektirmiyor.
Yapılmayan kontroller ve nedeni: N01 görünür ürün deneyimi veya gerçek Netsis/ödeme entegrasyonu içermez; bunlar sonraki görevlerin kabul kapsamındadır.
Migration / geri dönüş etkisi: Yeni V1 yalnız ayrı commerce PostgreSQL şemasında platform_metadata tablosu oluşturur; legacy Laravel/SQLite verisi ve kök Dockerfile değiştirilmedi. N01 rollback'i yeni uygulama çalışma alanlarının kaldırılmasıyla legacy runtime'ı etkilemez.
Kalan dış bağımlılık: N01 için yok. 30 Eylül 2026 için duyurulan Next.js 16.3.7 güvenlik sürümü çıkınca aynı minor içindeki patch N02 başlamadan/merge öncesi tekrar doğrulanacak.
Sıradaki hazır görev: N02 tasarım sistemi, N04 katalog/görsel veri modeli ve N09 müşteri hesabı paralel olarak HAZIR; öncelikli yürüyüş N02 → N03.
```

```text
Görev / durum: N02 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: b6090616b94e43f00829b33a3acf9132ca8886da / a0903f8dc47caff7165f8c83ef79d85797ed60d3 / #4
Değişen dosyalar: packages/ui tasarım token'ları, BrandLogo, ikonlar, Button, TextInput, ProductCard, responsive Header, Modal ve Drawer; apps/storefront /ui-kit galerisi, Playwright browser testleri ve storefront lockfile; packages/ui/REFERANSLAR.md; Platform CI tarayıcı doğrulaması.
Karşılanan kabul ölçütleri: 29 Harf kimliğinde tutarlı bileşen galerisi oluşturuldu; mevcut public/dist/img/logo.svg “AVM B2B” taşıdığı için B2C'de kullanılmadı ve geçici 29 Harf AVM yazı logosu uygulandı; rakip logo/marka varlığı eklenmedi; masaüstü 1440 px ve mobil 390 px kanıtları üretildi; modal ve drawer klavyeyle açılıp Escape ile kapanıyor; görünür focus sistemi ve ana renk kontrast eşikleri test edildi.
Çalıştırılan komutlar ve sonuç: Platform CI run #13 (36113014297) başarılı — storefront typecheck/build + Playwright Chromium browser testi, admin typecheck/build, OpenAPI generate/typecheck, commerce-api PostgreSQL Testcontainers + actuator health smoke. Legacy CI run #24 (36113014267) başarılı. Son deterministik doğrulamada storefront npm ci kullanılacak.
UI / API / DB / EXT kanıtı: GitHub Actions artifact 10852999137 “n02-design-system-screenshots” içinde 1440 px galeri, 390 px mobil galeri ve açık mobil drawer ekran görüntüleri bulunuyor. Browser testinde modal/drawer klavye davranışı, focus görünürlüğü ve seçili renk çiftlerinin en az 4.5:1 kontrastı doğrulandı. API/DB/EXT N02 kapsamı değil; mevcut backend smoke regresyon olarak yeşil kaldı.
Yapılmayan kontroller ve nedeni: Yetkili final B2C logo varlığı repo içinde yok; geçici yazı logosu kullanılıyor. Üretim katalog/checkout akışları N03 ve sonraki görevlerin kapsamıdır.
Migration / geri dönüş etkisi: DB migration yok. Değişiklikler yeni UI paketi/storefront ve CI browser doğrulamasıyla sınırlı; legacy Laravel runtime kaldırılmadı.
Kalan dış bağımlılık: Yalnız final yetkili B2C logo varlığı. N02 tamamlanmasını engellemiyor.
Sıradaki hazır görev: N03 ana sayfa/kategori/ürün detay önizlemesi HAZIR; N04 ve N09 da bağımsız HAZIR.
```

```text
Görev / durum: N03 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 81f1523fa272c66afd1dde32ac6bb2635e06613f / 6ed5473ac92f2356e11b1eda24a754109f7d7cc6 / #5
Değişen dosyalar: apps/storefront ana sayfa, kategori/liste, ürün detay, sentetik demo katalog, SVG demo ürün görselleri, loading/empty/error durumları ve Playwright akışları; packages/ui header/product card; contracts/openapi katalog preview şemaları.
Karşılanan kabul ölçütleri: Üst arama, masaüstü mega menü, kategori kısayolları, kampanya alanları ve ürün grupları olan gerçek mağaza ana sayfası oluşturuldu; kategori sayfasında breadcrumb, sıralama, masaüstü filtre sütunu ve mobil filter drawer var; ürün detayında galeri, ürün bilgisi, demo fiyat, satın alma paneli ve mobil sabit CTA var. Üç sayfa masaüstü/mobil gezilebilir. Loading, empty ve error durumları mevcut. Tüm ürün/fiyat/stok verisi sentetik demo olarak açıkça işaretli; gerçek değerlendirme/indirim/stok/satış iddiası yok.
Çalıştırılan komutlar ve sonuç: Platform CI run #20 (36116628517) başarılı — storefront npm ci/typecheck/build + Chromium Playwright, admin build/typecheck, OpenAPI generate/typecheck, commerce-api PostgreSQL Testcontainers + actuator health smoke. Legacy CI run #31 (36116628494) başarılı.
UI / API / DB / EXT kanıtı: GitHub Actions artifact 10855034885 “storefront-browser-screenshots” içinde 1440 px ana sayfa ve ürün detay, 390 px kategori boş durum ve ürün detay görüntüleri bulunuyor. Playwright ana sayfa → kategori → ürün detay, mobil filtre drawer, empty state, mobil satın alma CTA/modal ve kontrollü error state akışlarını doğruladı. API/DB gerçek katalog bağlantısı N07 kapsamındadır.
Yapılmayan kontroller ve nedeni: Yetkili gerçek ürün fotoğrafları, final B2C logo, gerçek stok/fiyat ve ödeme/kargo verileri dış girdilere/sonraki görevlere bağlı; N03 yalnız test/staging storefront önizlemesidir.
Migration / geri dönüş etkisi: DB migration yok. Legacy Laravel runtime kaldırılmadı.
Kalan dış bağımlılık: Final B2C marka varlığı ve gerçek katalog görselleri. N03 kabulünü engellemiyor.
Sıradaki hazır görev: N04 katalog ve görsel veri modeli ile N09 müşteri hesabı HAZIR. N07, N04 tamamlandıktan sonra N03 ile birlikte hazır olacak.
```

```text
Görev / durum: N04 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: c540e9fa9fda84825fe0d597507a8684565ae78a / bb6942fa949e85be338bbf2498f36bc5cd77b316 / #6
Değişen dosyalar: commerce-api Flyway V2 katalog şeması; Product/SKU, marka, kategori ağacı, özellik/opsiyon, varyant, sıralı görsel ve sync kayıtları; public katalog repository/controller; S3-compatible image storage adapter, boyut/tür doğrulaması ve HTTPS CDN policy; application media config; OpenAPI katalog sözleşmesi; Testcontainers ve media unit testleri; N04 tasarım notu.
Karşılanan kabul ölçütleri: PostgreSQL migration temiz DB'de V1→V2 tekrar kurulabiliyor; ERP product/SKU kimliği ve product slug benzersiz constraint ile korunuyor; ERP aktivitesi ile B2C yayın statüsü ayrıldı; yalnız aktif + PUBLISHED + published_at zamanı gelmiş ürün public API'de görünüyor; draft/pasif/gelecek ürün 404; ürün görsel sort_order sırası ve SKU variant_key/attribute option seçimi repository'de korunuyor; image/jpeg/png/webp dışında tipler, limit üstü dosyalar ve geçersiz dimension reddediliyor; object storage public URL'si yalnız HTTPS CDN tabanından üretiliyor.
Çalıştırılan komutlar ve sonuç: Platform CI run #31 (36126461750) başarılı. Commerce API Maven verify: 7 test, 0 failure/error; PostgreSQL 18.6 Testcontainers üzerinde Flyway V2 uygulandı. CatalogSchemaIntegrationTests 3/3, CatalogImageStorageTests 3/3 ve temel application testi başarılı; actuator smoke başarılı. Storefront/admin build+typecheck ve browser regresyonu başarılı. Legacy CI run #42 (36126461752) başarılı.
UI / API / DB / EXT kanıtı: DB: Flyway logu schema'yı v2'ye taşıdı; duplicate ERP identity/slug constraint testleri beklenen DataAccessException ile doğrulandı. API: /api/v1/catalog/products/{slug} görünür üründe 200, draft/pasif/gelecek üründe 404. Görsel/varyant: sort_order 0→1 ve color-black/color-white varyant seçimi test edildi. EXT: gerçek S3/CDN credential'ı kullanılmadı; adapter mock S3Client ile request üretimi, validation ve CDN URL policy üzerinden doğrulandı.
Yapılmayan kontroller ve nedeni: Gerçek S3 bucket/CDN upload smoke yapılmadı çünkü credential dış girdisi verilmedi; adapter varsayılan kapalıdır ve secret repository'ye yazılmaz. Gerçek Netsis katalog/fiyat/stok semantiği N06 kapsamındadır.
Migration / geri dönüş etkisi: V2 yalnız ayrı commerce PostgreSQL'de yeni catalog_* tabloları oluşturur; legacy Laravel tablolarına dokunmaz. Rollback için V2 tabloları bağımlılık sırasıyla kaldırılabilir; mevcut V1 platform_metadata etkilenmez.
Kalan dış bağımlılık: N04 için bloklayıcı yok. Gerçek S3/CDN secret'ları ve Netsis erişimi sonraki entegrasyon aşamalarında sağlanacak.
Sıradaki hazır görev: N05 Netsis sync çekirdeği, N07 storefront gerçek katalog API bağlantısı ve N10 merkezi fiyatlama çekirdeği HAZIR. Sıralı yürüyüşte sıradaki N05.
```

```text
Görev / durum: N05 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: dbaa14ae116f47238958b618251e641f5d8f9382 / d890c8d57bcaa53ee92d46fd670bcaf61be4b017 / #7
Değişen dosyalar: Java CatalogGateway sözleşmesi, disabled adapter/config; Product/SKU snapshot ve FULL/DELTA page contract'ları; sourceRevision/checksum projection writer; catalog sync service/run kayıtları; PostgreSQL advisory lock eşzamanlılık koruması; Flyway V3 source_revision/sync sayaçları/durable_jobs; SKIP LOCKED job queue, retry/backoff, stale lock recovery, scheduled worker; N05 teknik notu ve sahte gateway/integration testleri.
Karşılanan kabul ölçütleri: Tekrar sync duplicate Product/SKU üretmiyor; aynı Product/SKU için paralel full sync advisory lock + unique constraint ile güvenli; düşük sourceRevision STALE olarak kaydedilip yeni veriyi ezmiyor; aynı revision farklı payload conflict ile fail ediyor; B2C slug/açıklama/publication/görsel verisi ERP sync'te korunuyor; yarıda hata veren FULL sync eksik ürünleri topluca pasifleştirmiyor; yalnız tamamlanmış FULL sonrası eksikler silinmeden is_active=false oluyor; disabled gateway başarısız sync run kaydediyor ve sahte başarı dönmüyor; durable worker exponential backoff, max attempt ve stale RUNNING recovery ile restart sonrası işi tekrar alabiliyor.
Çalıştırılan komutlar ve sonuç: Platform CI run #37 (36128014934) başarılı. Maven verify: 17 test, 0 failure/error. N05 CatalogSyncCoreIntegrationTests 7/7, CatalogGatewayContractTests 3/3; N04 katalog/media regresyon testleri ve temel application testi de başarılı. PostgreSQL 18.6 Testcontainers üzerinde Flyway V1→V2→V3 uygulandı; actuator health smoke başarılı. Storefront/admin typecheck+build ve Playwright browser regresyonu başarılı. Legacy CI run #48 (36128014827) başarılı.
UI / API / DB / EXT kanıtı: DB: V3 source_revision ve durable_jobs şeması temiz PostgreSQL'de kuruldu. Eşzamanlı iki FULL sync aynı ERP Product/SKU üzerinde tek kayıt bıraktı. Eski revision fiyat/stok/name değerini ezmedi. Hatalı ikinci sayfalı FULL mevcut ürünü aktif bıraktı. Worker retry sonrası available_at ileri taşındı; ikinci attempt başarılı oldu; stale RUNNING lock başka worker tarafından recover edilip attempt 2'de tamamlandı. EXT: sahte CatalogGateway kullanıldı; gerçek Netsis çağrısı yapılmadı.
Yapılmayan kontroller ve nedeni: Gerçek Netsis REST/NetOpenX endpoint, auth, firma/şube/depo, perakende fiyat listesi ve gerçek delta/version alanı bilinmediği için adapter uygulanmadı; bunlar N06 dış girdisidir. Worker varsayılan CATALOG_SYNC_WORKER_ENABLED=false; gerçek adapter doğrulanmadan otomatik ERP trafiği başlamaz.
Migration / geri dönüş etkisi: V3 ayrı commerce PostgreSQL'de catalog_products/catalog_skus'a source_revision, sync tablosuna sayaç/revision ve durable_jobs tablosu ekler. Legacy Laravel DB'ye dokunmaz. V3 geri alınırken önce durable_jobs düşürülür ve ek kolon/constraint'ler kaldırılır; katalog verisi silinmez.
Kalan dış bağımlılık: N05 için bloklayıcı yok. N06 için Netsis sürümü, erişim yöntemi, test firma/şube/depo, B2C fiyat listesi ve delta/version semantiği gerekli.
Sıradaki hazır görev: N06 gerçek Netsis katalog bağlantısı HAZIR; N07 storefront gerçek katalog API bağlantısı ve N10 fiyatlama da HAZIR. Sıralı yürüyüşte sıradaki N06.
```

```text
Görev / durum: N06 / DIS_BAGIMLILIK
Base commit / değişiklik commit'i / PR: 01d28f90f899d4809dee836df2cda1d2d5ceffd4 / dış bağımlılık ve EXT kabul runbook kaydı / hazırlanıyor
Değişen dosyalar: docs/gpt-5.6/N06-NETSIS-EXT-DOGRULAMA.md; NETSIS_ENTEGRASYON.md durum notu; ILERLEME.md.
Karşılanan kabul ölçütleri: N06 başlamadan repository ve Railway runtime konfigürasyonu kontrol edildi. Gerçek Netsis sürümü, REST/NetOpenX erişim yöntemi, base URL/auth sözleşmesi, firma/şube/depo, B2C fiyat listesi, KDV semantiği ve delta/version alanı mevcut olmadığı doğrulandı. Görev kartındaki kural gereği endpoint/auth uydurulmadı ve N06 TAMAMLANDI sayılmadı. Yetkili ortam geldiğinde uygulanacak adapter yolu ve gerçek EXT kabul koşusu ayrıntılı runbook olarak kaydedildi.
Çalıştırılan komutlar ve sonuç: GitHub repo aramasında NETSIS_* kullanımları yalnız .env.example/config/docs placeholder'ları olarak bulundu; gerçek değer yok. Railway commerce-api runtime variable isimleri kontrol edildi ve NETSIS_* değişkeni bulunmadı. Gerçek dış servis çağrısı yapılmadı.
UI / API / DB / EXT kanıtı: EXT: gerçek bağlantı bilgisi olmadığı için gerçek Netsis isteği yok; bu N06'nın DIS_BAGIMLILIK kanıtıdır. N05 fake gateway/PostgreSQL sync çekirdeği main'de yeşil kalmaktadır. UI/API/DB bu kartta yeni runtime değişikliği içermiyor.
Yapılmayan kontroller ve nedeni: Ürün/fiyat/stok gerçek okuma, delta, KDV/depo eşleme, iki tekrar sync ve hata kurtarma EXT kabulü yapılamadı; gerekli yetkili Netsis test ortamı ve sözleşme bilgileri sağlanmadı.
Migration / geri dönüş etkisi: Yok; runtime kodu veya DB migration değiştirilmedi.
Kalan dış bağımlılık: Netsis ürün/sürüm; REST veya NetOpenX yöntemi; test endpoint/host; auth; firma; şube; depo/depo kümesi; B2C fiyat listesi; KDV semantiği; delta/version alanı; kontrollü test stok kodu/SKU.
Sıradaki hazır görev: N07 storefront'u gerçek commerce katalog API'sine bağlama HAZIR ve N06 dış girdisini beklemeden test projection'ı ile ilerleyebilir. N10 ve N09 da HAZIR.
```

```text
Görev / durum: N07 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 24dd8d1006c09582c6b3b986da2885bd89b09467 / 8b87bfa9ee6c7dfd0bb49e09524b83bf6d2b5efb / #9
Değişen dosyalar: commerce-api public kategori, kategori ürünleri, genel ürün pagination ve ürün detay endpoint'leri; Redis public katalog cache/generation invalidation; N05 CatalogProjectionWriter cache invalidation bağlantısı; application Redis/cache config; OpenAPI 0.4 sözleşmesi; infra Redis; N07 PostgreSQL fixture; storefront SSR catalog-data adapter, kategori/ürün/ana sayfa API modu, API ürününü saklayan test sepeti; Playwright API integration spec; Platform CI catalog-integration işi.
Karşılanan kabul ölçütleri: Storefront varsayılan olarak server-side commerce katalog API'sinden okuyor; fixture modu yalnız UI regresyon/test için açıkça seçiliyor. API yalnız is_active=true + PUBLISHED + published_at<=now() + aktif ve public_price dolu SKU ürünlerini yayınlıyor. Kategori listesi ve ürün listesi kararlı pagination kullanıyor. Redis yalnız PublicCatalogCategory/PublicCatalogPage/PublicCatalogProduct DTO'larını cache'liyor; kişisel hesap/sepet/fiyat verisi cache katmanına girmiyor. N05 projection writer CREATE/UPDATE veya full reconcile sonrası cache generation invalidate ediyor. Yayın dışı ürün public API/HTML'de görünmüyor. fiyat1/b2b_price/cost_price/purchase_price public JSON/HTML'de yok.
Çalıştırılan komutlar ve sonuç: Platform CI run #41 (36130764070) başarılı: storefront typecheck/build + fixture Playwright, admin typecheck/build, OpenAPI generate/typecheck, commerce-api Maven verify + actuator smoke, ayrıca ayrı catalog-integration PostgreSQL 18.6 + Redis 7.4 + Spring Boot + Next.js + Playwright zinciri. Maven verify: 19 test, 0 failure/error; PublicCatalogApiCacheIntegrationTests 2/2. Legacy CI run #54 (36130764084) başarılı.
UI / API / DB / EXT kanıtı: GitHub Actions artifact 10861403478 “n07-db-api-storefront” DB fixture'dan gelen Daily Grid Spiralli Defter ve Compact TR Klavye ürünlerinin gerçek API modu ekran görüntüsünü içeriyor. API boundary adımı iki public ürünü gördü, DRAFT ürünü ve yasak B2B fiyat alanlarını görmedi. Redis testinde ilk GET cache'lendi; CatalogProjectionWriter daha yüksek revision ile ad/fiyatı 100.00→125.50 güncelledi; invalidation sonrası ikinci GET yeni ad/fiyatı döndürdü. Kategori pagination page=0/1 ve size sınırları test edildi.
Yapılmayan kontroller ve nedeni: Gerçek Netsis ürünü/fiyatı/stoku kullanılmadı; N06 gerçek EXT girdisi olmadığı için DIS_BAGIMLILIK. N07 kabulü ayrı PostgreSQL test projection üzerinden tamamlandı. Elasticsearch arama/filtre N08 kapsamındadır.
Migration / geri dönüş etkisi: Yeni Flyway migration yok. Redis cache disposable ve public katalog projection'ın yeniden üretilebilir kopyasıdır; kapatıldığında API doğrudan PostgreSQL'den çalışır. Legacy Laravel DB/runtime değişmedi.
Kalan dış bağımlılık: N07 için bloklayıcı yok. Gerçek ERP kabulü N06'da beklemektedir.
Sıradaki hazır görev: N08 Elasticsearch arama ve filtreleri HAZIR. N09 müşteri hesabı ve N10 fiyatlama da bağımsız HAZIR.
```

```text
Görev / durum: N08 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 24939414725f974566f68d0eac05b50f55176c11 / 12de479c82e01c8010677895388db699c8c0f5bd / #10
Değişen dosyalar: Flyway V4 search_index_outbox; Elasticsearch HTTP/config/index manager; versioned index + atomik alias swap + full rebuild; transactional search outbox + durable retry/recovery worker; N05 projection writer outbox bağlantısı; Türkçe fuzzy search, SKU/barkod exact match, kategori/marka/fiyat/özellik filtreleri ve stabil sıralama/pagination; PostgreSQL SQL fallback; public-result hydrator; /api/v1/search ve /api/v1/search/suggest; OpenAPI 0.5; storefront /arama ve global search formu; infra Elasticsearch 8.17.4; backend ve browser kabul testleri.
Karşılanan kabul ölçütleri: Elasticsearch yalnız yeniden üretilebilir discovery projection'ıdır; public ürün/fiyat cevabı Elasticsearch dokümanından doğrudan dönmez, hit productId sırası PostgreSQL public projection ile tekrar hydrate edilir. Türkçe/ascii sorgu ve typo toleransı; exact SKU/barkod; kategori, marka, fiyat ve attribute filtresi; price/newest/relevance stabil sıralama; pagination; öneri; full rebuild + versioned index + alias swap; sync transaction'ında outbox; worker retry/recovery; Elasticsearch kapalı/erişilemez durumda SQL fallback uygulanır. DRAFT ürün arama indeksine/public response'a girmez.
Çalıştırılan komutlar ve sonuç: Platform CI run #57 (36165459540) başarılı. Commerce API Maven verify: 20 test, 0 failure/error; ElasticsearchSearchIntegrationTests 1/1; mevcut N04/N05/N07 regresyon testleri de başarılı. PostgreSQL 18.6 Testcontainers üzerinde Flyway V1→V2→V3→V4 uygulandı. Elasticsearch 8.17.4 container gerçek HTTP index/search/alias akışında kullanıldı. Actuator smoke başarılı. Storefront/admin build+typecheck, OpenAPI generate/typecheck ve Playwright browser regresyonu başarılı. catalog-integration DB→API→storefront arama SQL fallback testi başarılı. Legacy CI run #70 (36165459548) başarılı.
UI / API / DB / EXT kanıtı: Elasticsearch entegrasyon testi cizgili/çizgili Türkçe araması, cizgilli typo, KEY-TR-01 SKU, 8693333333333 barkod, kirtasiye+paperco+maxPrice+renk:siyah birleşik filtre, page 0/1 stabil pagination, suggestion, ikinci full rebuild alias swap, N05 projection update sonrası outbox worker ile “Yenilenmiş Çizgili Defter” güncellemesi ve simüle Elasticsearch outage sonrası SQL_FALLBACK doğruladı. Browser testinde header araması /arama?q=... URL'sine gider; category/min/max/sort filtreleri URL ve formda korunur. API-mode integration browser testi Elasticsearch kapalıyken SQL fallback kaynağını ve public ürünü gösterir, DRAFT/B2B alanlarını göstermez. GitHub artifact storefront-browser-screenshots #10877986460 ve n07-db-api-storefront #10877811266 saklandı.
Yapılmayan kontroller ve nedeni: Railway/production Elasticsearch açılmadı; kullanıcı canlıyı kapalı istedi. Gerçek Netsis verisi kullanılmadı; N06 DIS_BAGIMLILIK olarak ayrı.
Migration / geri dönüş etkisi: V4 yalnız search_index_outbox tablosu/indexleri ekler. Elasticsearch indexleri disposable ve PostgreSQL'den full rebuild edilebilir; alias swap eski nesli atomik olarak değiştirir. Legacy Laravel DB değişmedi.
Kalan dış bağımlılık: N08 için bloklayıcı yok. Production Elasticsearch kapasite/secret/backup/operasyon ayarları N21 kapsamındadır.
Sıradaki hazır görev: N09 müşteri hesabı, adres ve favoriler HAZIR; sıralı yürüyüşte sıradaki N09.
```

```text
Görev / durum: N09 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 38c4f7f01a22c37182047f4ed8fc4a1800656e2c / gpt-5.6/n09-customer-account / #11
Değişen dosyalar: Flyway V5 müşteri hesap/session/token/adres/favori/rate-limit şeması; Spring Security HttpOnly session auth; CSRF double-submit koruması; BCrypt; rate limit; e-posta doğrulama ve parola reset tokenları; adres/favori sahipliği; storefront BFF, giriş/üyelik/hesabım ekranları; ürün kartı ve ürün detay favori aksiyonları; gerçek header hesap/favori/yardım/sipariş-takip rotaları; etkileşimli ürün galerisi; altı kategori ve on iki ürünlük yalnız preview amaçlı PostgreSQL katalog seeder'ı.
Karşılanan kabul ölçütleri: İki kullanıcı verisi birbirinden izole; session cookie localStorage'a yazılmıyor; CSRF state-changing account isteklerinde zorunlu; adres CRUD API'si sahiplik kontrollü; kalıcı favoriler yalnız giriş yapan kullanıcıya bağlı; logout session'ı revoke ediyor; register/login/reset rate-limitli. Tarayıcı akışında hesap oluşturma → doğrulama → giriş → adres → favori → logout doğrulanıyor. Ürün kartlarındaki kalp kontrolü inert değil.
Çalıştırılan komutlar ve sonuç: Legacy CI ve Platform CI; commerce-api Testcontainers, storefront typecheck/build, OpenAPI generate/typecheck, DB→API→storefront Playwright müşteri hesabı akışı.
UI / API / DB / EXT kanıtı: PostgreSQL 18.6 üzerinde V1→V5 migration; CustomerAccountSecurityIntegrationTests; catalog-api-integration müşteri hesabı Playwright akışı; storefront browser build. Preview katalog yalnız PREVIEW-* external id'lerle ve PREVIEW_CATALOG_SEED=true olduğunda eklenir.
Yapılmayan kontroller ve nedeni: Gerçek e-posta teslimatı N18 kapsamındadır; canlı storefront kullanıcı talebiyle bakım modunda tutulmaktadır. Gerçek Netsis ürün/fiyat/stok N06 dış girdisine bağlıdır.
Migration / geri dönüş etkisi: V5 yalnız customer_* tablolarını ekler. Preview seeder varsayılan kapalıdır ve gerçek ERP projection'ı yerine geçmez. Legacy Laravel DB/runtime etkilenmez.
Kalan dış bağımlılık: Gerçek e-posta sağlayıcısı N18; gerçek Netsis N06. Bunlar N09 güvenlik ve hesap çekirdeğini bloklamaz.
Sıradaki hazır görev: N10 fiyatlama tamamlandığında N11 misafir/kullanıcı sepeti açılır.
```

```text
Görev / durum: N10 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 1fccb8cd8f853db1780bd497878e09464465a399 / 38d3eefbd18ab2ac19397a5a0cd8272e4c36df9b / #14
Değişen dosyalar: Flyway V6 pricing_coupons ve idempotent redemption; sunucu SKU fiyat okuyucusu; BigDecimal KDV/net/brüt/indirim/kargo hesaplama; yüzde/sabit kupon; transaction + row lock kullanım limiti; /api/v1/pricing/quote; OpenAPI 0.6; PostgreSQL concurrency entegrasyon testleri.
Karşılanan kabul ölçütleri: Browser tutarı otorite değil; fiyat SKU public_price üzerinden sunucuda okunuyor. KDV yuvarlama, sabit/yüzde indirim, ücretsiz kargo eşiği, stok/adet doğrulaması ve tek kullanımlı kupon yarışı DB transaction içinde doğrulandı. Aynı redemption key tekrarında ikinci kullanım sayılmıyor.
Çalıştırılan komutlar ve sonuç: CI run #104 ve Platform CI run #91 başarılı; pricing testleri PostgreSQL Testcontainers üzerinde geçti, storefront/admin build ve OpenAPI generate/typecheck başarılı.
UI / API / DB / EXT kanıtı: PricingIntegrationTests; /api/v1/pricing/quote sözleşmesi; V6 migration. Gerçek kargo sağlayıcısı/tarife servisi kullanılmıyor; kargo tutarı konfigürasyonla yönetiliyor.
Yapılmayan kontroller ve nedeni: Gerçek ödeme N14, gerçek Netsis KDV/fiyat semantiği N06 dış bağımlılıktır. Bu nedenle N10 çekirdeği provider/ERP kabulü yerine deterministik sunucu hesaplama katmanını tamamlar.
Migration / geri dönüş etkisi: V6 yalnız pricing_* tablolarını ekler. Legacy Laravel DB/runtime etkilenmez.
Kalan dış bağımlılık: N10 için bloklayıcı yok.
Sıradaki hazır görev: N11 misafir ve kullanıcı sepeti HAZIR.
```

```text
Görev / durum: N11 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 7e7022f37827d97dc77a817eaf39c724efa20aa4 / gpt-5.6/n11-server-cart-v2 / #15
Değişen dosyalar: Flyway V7 commerce_carts/cart_items; HttpOnly guest cart cookie; customer/guest cart repository ve service; idempotent guest→customer merge; cart CSRF; server pricing quote entegrasyonu; storefront cart BFF/provider; kalıcı sepet UI; fiyat/stok değişiklik uyarıları; cart API/OpenAPI 0.7; API/browser concurrency ve merge testleri.
Karşılanan kabul ölçütleri: Misafir sepeti HttpOnly cookie ile sunucuda kalıcı; farklı guest cookie başka sepeti okuyamaz. Girişte guest→customer merge tek seferlik ve idempotent; tekrar giriş miktarı ikiye katlamaz. Eşzamanlı sekme eklemelerinde cart-row lock kayıp güncellemeyi engeller. SKU/adet sınırları, güncel stok ve satış durumu sunucuda doğrulanır. Sepette gözlenen fiyat/stok ile güncel katalog değerleri karşılaştırılır ve değişiklik kullanıcıya açıkça işaretlenir.
Çalıştırılan komutlar ve sonuç: Legacy CI run #116 başarılı. Platform CI run #103 başarılı: commerce-api PostgreSQL Testcontainers, storefront/admin build, OpenAPI generate/typecheck, fixture browser regresyonu ve DB→API→storefront N11 Playwright akışı.
UI / API / DB / EXT kanıtı: CartIntegrationTests guest persistence/isolation, 20 adet sınırı, fiyat/stok değişimi, guest→customer idempotent merge ve concurrent-tab increment senaryolarını doğruladı. API-mode Playwright sepet ekleme → reload → kayıt/giriş merge → logout/login sonrası aynı miktar akışını doğruladı; n11-server-cart screenshot artifact'ı CI'da üretildi.
Yapılmayan kontroller ve nedeni: Gerçek checkout/sipariş/ödeme N12–N14 kapsamındadır. Canlı storefront kullanıcı talebiyle bakım modunda tutulmaktadır.
Migration / geri dönüş etkisi: V7 commerce_carts ve commerce_cart_items tablolarını ekler; katalog SKU FK'si restrict ile korunur. Guest token'ın yalnız hash'i DB'de tutulur. Legacy Laravel DB/runtime etkilenmez.
Kalan dış bağımlılık: N11 için dış sağlayıcı bağımlılığı yok.
Sıradaki hazır görev: N12 checkout ekranları ve N13 sipariş/rezervasyon domain modeli HAZIR.
```

```text
Görev / durum: N12 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 67be68c3abea15caac4a8ad77e64ee83bc22b935 / gpt-5.6/n12-checkout / #16
Değişen dosyalar: Flyway V8 checkout_drafts; CheckoutProperties/Repository/Service/Controller; session+CSRF korumalı checkout API; adres/fatura sahiplik doğrulaması; STANDARD teslimat ve opsiyonel kupon; quote fingerprint ve stale quote yenileme; koşul sürümü/expiry; OpenAPI 0.8; storefront checkout BFF/client; mobil adres→teslimat→ödeme wizard; güvenli login return path; sepetten checkout girişi.
Karşılanan kabul ölçütleri: Checkout yalnız müşteri session'ı ile açılır; mutasyonlarda CSRF zorunlu. Teslimat/fatura adresleri hesap sahipliği ile doğrulanır. Fiyat/stok/kupon sunucu N10 quote'u ile yeniden hesaplanır. Sepet veya fiyat değişirse quote fingerprint değişir, koşul kabulü sıfırlanır ve eski toplam kullanıcıya gösterilir. Draft süresi dolunca checkout ADDRESS adımına güvenli şekilde resetlenir. Mobil Playwright akışı adres → teslimat → ödeme sınırını tamamlar. Gerçek ödeme düğmesi provider bağlanana kadar kapalıdır.
Çalıştırılan komutlar ve sonuç: Legacy CI run #121 başarılı. Platform CI run #108 başarılı: commerce-api PostgreSQL Testcontainers, storefront/admin typecheck+build, OpenAPI generate/typecheck ve DB→API→storefront mobil checkout Playwright akışı geçti.
UI / API / DB / EXT kanıtı: CheckoutIntegrationTests session/CSRF, adres sahipliği, quote refresh, koşul sürümü ve expiry senaryolarını doğruladı. API-mode Playwright N12 Browser hesabı ile adres oluşturdu, ürünü kalıcı sepete ekledi, checkout adres ve teslimat adımlarını geçti, koşulu sunucuda onayladı ve gerçek ödeme düğmesinin disabled kaldığını doğruladı; n12-checkout-mobile.png artifact'ı üretildi.
Yapılmayan kontroller ve nedeni: Gerçek ödeme sağlayıcısı ve 3D Secure N14 kapsamındadır. Gerçek kargo sağlayıcısı/ETA olmadığı için teslim tarihi uydurulmadı; yalnız konfigüre kargo ücreti gösterilir. Production satış koşulu sürümü yetkili içerik sağlanana kadar UNCONFIGURED kalabilir. Canlı storefront kullanıcı talebiyle bakım modunda tutulmaktadır.
Migration / geri dönüş etkisi: V8 yalnız checkout_drafts tablosunu/indexlerini ekler. Sipariş veya ödeme kaydı oluşturmaz; legacy Laravel DB/runtime etkilenmez.
Kalan dış bağımlılık: N12 çekirdeği için bloklayıcı yok. Production hukuki metin sürümü ve gerçek ödeme/kargo sağlayıcı girdileri sonraki görevlerdedir.
Sıradaki hazır görev: N13 sipariş, stok rezervasyonu ve ödeme domain modeli HAZIR. N14 provider entegrasyonu N13 sonrası açılır.
```

```text
Görev / durum: N13 / TAMAMLANDI
Base commit / değişiklik commit'i / PR: 7403f86f39d1c1a5e0db5a1917b3c0c1aa3a5fd8 / gpt-5.6/n13-order-reservation / #17
Değişen dosyalar: Flyway V9 commerce_orders/order_lines, inventory_reservations, payment_attempts ve durable reconciliation queue; immutable sipariş/adres/fiyat snapshot'ları; Idempotency-Key koruması; order-first row locking; stok rezervasyon expiry; başarılı capture'da atomik stok tüketimi; geç capture'da PAYMENT_REVIEW ve reconciliation; SKIP LOCKED worker claim + exponential retry; OpenAPI 0.9; PostgreSQL concurrency/timeout/late-payment testleri.
Karşılanan kabul ölçütleri: Aynı checkout/idempotency key tekrarında ikinci sipariş oluşmaz. Son stok için paralel iki müşteri yarışında yalnız bir rezervasyon kazanır. Sipariş oluşturulduktan sonra katalog fiyatı/adres kaynağı değişse de OrderLine ve adres snapshot değişmez. Zamanında capture rezervasyonu CONSUMED yapar, yerel stock_quantity projection'ını transaction içinde düşürür ve siparişi PAID yapar. Rezervasyon süresi dolduktan sonra gelen capture PAYMENT_REVIEW + LATE_CAPTURED olur ve durable reconciliation job üretir. Tutar/para birimi uyuşmazlığı reddedilir; duplicate capture idempotent ele alınır. Expiry/payment lock sırası order→reservation olacak şekilde eşitlendi.
Çalıştırılan komutlar ve sonuç: CI run #128 başarılı. Platform CI run #115 başarılı: commerce-api PostgreSQL Testcontainers, storefront/admin build, OpenAPI generate/typecheck ve catalog integration regresyonu geçti.
UI / API / DB / EXT kanıtı: OrderDomainIntegrationTests idempotency, immutable snapshot, son-stok concurrency yarışı, başarılı capture+stok düşümü, timeout, late capture, reconciliation retry/backoff ve amount/currency mismatch senaryolarını doğruladı. Gerçek provider/webhook çağrısı N14'e bırakıldı.
Yapılmayan kontroller ve nedeni: Gerçek ödeme sağlayıcısı sandbox, 3D Secure ve signed webhook N14 dış bağımlılığıdır. Gerçek Netsis sipariş aktarımı N15 kapsamındadır. Canlı storefront kullanıcı talebiyle bakım modunda tutulmaktadır.
Migration / geri dönüş etkisi: V9 yalnız yeni order/reservation/payment/reconciliation tablolarını ekler; mevcut katalog, sepet ve checkout verisini dönüştürmez. Sipariş snapshot'ları kaynak tablolardaki sonradan değişikliklerden etkilenmez. Legacy Laravel DB/runtime etkilenmez.
Kalan dış bağımlılık: N13 için bloklayıcı yok. N14 için seçilecek ödeme sağlayıcısı hesabı/sandbox secret/webhook sözleşmesi gerekir.
Sıradaki hazır görev: N14 gerçek ödeme sağlayıcısı ve 3D Secure HAZIR; N15 Netsis sipariş aktarımı ve N16 hesap sipariş geçmişi de N13 sonrası açıldı.
```

## Her görev sonrası kayıt şablonu

```text
Görev / durum:
Base commit / değişiklik commit'i / PR:
Değişen dosyalar:
Karşılanan kabul ölçütleri:
Çalıştırılan komutlar ve sonuç:
UI / API / DB / EXT kanıtı:
Yapılmayan kontroller ve nedeni:
Migration / geri dönüş etkisi:
Kalan dış bağımlılık:
Sıradaki hazır görev:
```
