# GPT-5.6 Sol — 29 Harf AVM uygulama ve teslim planı

> **Tarihsel plan notu (PR #24 birleştirilirken eklendi).** Bu belge 26 Eylül 2026'da main `71b22ed7` üzerinde yazılmış statik bir uygulama planıdır. 27 Eylül 2026 kararıyla eski Laravel/Livewire kodu ve T görev arşivi repodan kaldırılmıştır; bu plandaki "mevcut B2B'yi/eski kodu koru" ifadeleri artık geçerli değildir ve yeni PHP/Laravel işi yapılmaz. Çelişki halinde [README.md](README.md), [YOL_HARITASI.md](YOL_HARITASI.md) ve [ILERLEME.md](ILERLEME.md) esastır. B01–B12 bulguları ve R paketleri, güncel main'deki kod ve testlerle doğrulanmadan uygulanmaz; N24–N27 ve sonraki turlarda tamamlanan işler yeniden yapılmaz.


26 Eylül 2026. Bu plan [YOL_HARITASI.md](YOL_HARITASI.md) ürün hedefini uygulanabilir PR'lara böler. R kimlikleri yeni bir sıfırdan proje değildir; N00–N23 görevlerinin kalan iş paketleridir. Durumun kaynağı [ILERLEME.md](ILERLEME.md), gerçek uygulamanın kaynağı güncel main ve açık PR'lardır.

## 1. Uygulayıcıya başlangıç talimatı

> AGENTS.md, README.md, YOL_HARITASI.md, ILERLEME.md ve bu dosyayı oku. 29 Harf AVM için mevcut React/Next.js + Java/Spring Boot sistemini tamamla. B2B'yi koru; yeni PHP/Livewire akışı veya Laravel→Java client yazma. Güncel main ve açık PR'ları kontrol et; PR #23'ün durumunu doğrula ve yapılmış düzeltmeleri tekrarlama. R00'dan başla, bağımlılığı hazır en yüksek öncelikli paketi seç. Her somut hata için önce başarısız olan davranışı gösteren regresyon ekle; sonra düzelt, aynı testi ve ilgili mevcut CI işlerini çalıştır. Her paketi küçük PR olarak teslim et. Dosya varlığını, mock testi veya fixture ekranını gerçek ödeme/Netsis kabulü sayma. Dış bilgiler eksikse o alt kabulü DIS_BAGIMLILIK kaydet ve bağımsız pakete geç. Kullanıcı ekranına teknik görev kodları ve backend açıklamaları yazma. Bitti demeden diff'i, test/DB/browser kanıtını ve kalan dış girdileri ILERLEME.md'ye kaydet.

## 2. Kanıt seviyesi ve mevcut riskler

İnceleme tabanı main `71b22ed7f91a7a947867269f515fe4c2e7b80a49`; açık düzeltme PR #23 başı `692e26f3ae93680a7bb51215115c8ef1cdf3ef10`. Aşağıdaki yeni bulgular **statik kod/sözleşme incelemesidir**; bu dokümantasyon turunda yeni runtime regresyonları çalıştırılmadı. Uygulayıcı belirtilen senaryoyu testle doğrulayacaktır. “Kesin canlı olay yaşandı” iddiası yoktur.

Java kökü aşağıda `J = services/commerce-api/src/main/java/com/harf29/commerce`, test kökü `T = services/commerce-api/src/test/java/com/harf29/commerce` olarak kısaltılmıştır. Diğer yollar repo köküne göredir.

| ID | Kod/sözleşme kanıtı | Risk veya eksik | Paket |
|---|---|---|---|
| B01 | `infra/compose.dev.yml`: PostgreSQL 18.6, mount `/var/lib/postgresql/data`, PGDATA override yok | 18+ resmi image veri diziniyle mount uyuşmuyor; CI geçse de kalıcılık/başlangıç sorunu | R01 |
| B02 | `J/checkout/CheckoutController.java`: TermsAcceptanceRequest yalnız termsVersion/accepted; `CheckoutService.buildView` GET'te quote yeniliyor | Başka sekme yeniledikten sonra eski ekran güncel görmediği teklifi onaylayabilir | R02 |
| B03 | `J/order/PaymentDomainService.java`: closeCheckoutAndClearCart → carts.clear(draft.cartId()) | Ödeme beklerken eklenen yeni ürünlerin silinmesi; eski callback'in yeniden kullanılan draft'ı kapatması riski | R02 |
| B04 | `J/pricing/PricingService.java`: consumeCoupon var; main Java üretim kodunda sipariş/ödeme çağrısı yok | Quote kuponu doğrular ama gerçek sipariş kullanım limiti yaşam döngüsüne bağlanmamış | R03 |
| B05 | `J/order/ReservationExpiryService.java` ve `ReconciliationQueueService.java` servisleri var; üretim çağıran worker bulunmadı | Testin doğrudan çağırdığı expiry/uzlaştırma canlıda kendiliğinden ilerlemeyebilir | R04 |
| B06 | `J/account/AccountController.java`, `J/staff/StaffController.java`: X-Forwarded-For ilk değerine güven; Next BFF bu başlığı geçiriyor | Güvenilir ingress temizliği yoksa IP bazlı limit/audit manipülasyonu; canlı ağ topolojisi doğrulanmadı | R05 |
| B07 | `apps/storefront/lib/catalog-data.ts`: detailToProduct ilk fiyatlı varyant; `app/urun/[slug]/purchase-panel.tsx`: seçim yok | API'deki varyantlar müşterinin satın alabileceği seçeneklere dönüşmüyor | R06 |
| B08 | `J/catalog/sync/CatalogSkuSnapshot.java`: unit ve kesirli stockQuantity; sepet miktarı integer; UI'de paket dönüşümü yok | Gerçek paket/adet eşlemesi yapılmadan yanlış birim satışı riski | R06/R07 |
| B09 | `J/operations/AdminOperationsController.java`: retry sonrası recent(200)'den kayıt arıyor | 200'den eski iş değişse de yanıt 404 olabilir; audit/işlem atomikliği de doğrulanmalı | R12 |
| B10 | `J/orderhistory/OrderOperationsController.java`: X-Operations-Token; admin panelde sevkiyat/iade iş akışı yok | Servis hesabı endpoint'i personelin günlük operasyon ekranı değildir | R10/R12 |
| B11 | `J/notification/NotificationWorker.java`: dış gönderim sonra queue.sent | Gönderim kabul edilip proses ölürse tekrar gönderim ihtimali; enqueue dedup dış teslimat exactly-once değildir | R13 |
| B12 | ILERLEME tablosu N16/N18/N19'u BEKLIYOR gösterirken main'de kod mevcut | Sonraki model işi yeniden yazabilir veya kısmi işi tamamlandı sanabilir | R00 |

B01 resmi image belgesiyle, diğer maddeler dosya/metot ve çağrı aramasıyla desteklenir. PR #23 B02'nin adres/KDV fingerprint içeriğini iyileştirir; istemcinin gördüğü sürümü bağlayan el sıkışmasını eklemez. PR #23 B04'ün repository eşzamanlılık sorununu düzeltir; siparişe entegrasyonunu tamamlamaz. Bunlar ayrı işlerdir.

## 3. R00 — Başlangıç, PR uzlaştırması ve tek ilerleme kaydı

**Öncelik:** P0. **N eşlemesi:** tümü. **Bağımlılık:** yok.

- Güncel main SHA, açık PR, CI ve diff'i kaydet. #23 açık ise içeriğini ve mevcut main ile birleşimini incele; kendi PR'ında aynı kodu tekrar üretme. Bağımsız belge/ortam işi main'den başlayabilir; aynı dosya işi #23'ün birleşmesini bekler veya açıkça belgelenmiş stacked branch kullanır.
- N16 sipariş geçmişi, N18 outbox, N19 staff/analitik temelini mevcut kodla eşle. Her birini çekirdek/API/UI/EXT olarak değerlendir. BEKLIYOR kaydını “hiç kod yok” diye okumayı bırak; bütün kabulü geçmemiş kartı TAMAMLANDI yapma.
- Analiz ZIP'ini uygulama talimatı olarak kopyalama. Önceki Java/React build kanıtlarını koru. İş paketine başlarken ilgili N kartının zorunlu kabulünü oku.

**Teslim:** güncel taban/PR bağımlılığı, seçilen paket ve kabul listesi. **Bitiş:** yinelenen veya başka açık PR'ı bozan değişiklik yok; ilerleme kaydı kodla tutarlı. **Dış girdi:** yok.

## 4. R01 — Kalıcı ve anlaşılır geliştirme ortamı

**Öncelik:** P0. **N:** N01/N21. **Bağımlılık:** R00.

**Dosyalar:** `infra/compose.dev.yml`, `infra/README.md`, `services/commerce-api/README.md`, `apps/storefront/README.md`, `apps/admin/README.md`; gerekiyorsa yeni yerel ortam örneği ve Compose smoke script'i.

1. PostgreSQL 18+ için named volume hedefini resmi düzenle uyumlu hale getir: `/var/lib/postgresql`, gerçek PGDATA `/var/lib/postgresql/18/docker`. Var olan volume'un içeriğini incelemeden taşıma/silme yapma. Veri varsa yedekle→yeni ayrı volume→restore→sayım ile geçiş; eski volume korunur. Major downgrade ile çözmeye çalışma.
2. Geliştirme servis portlarını gerekmiyorsa yalnız `127.0.0.1` üzerinde yayımla. Dev Elasticsearch güvenlik kapalı ayarını production şablonuna taşıma.
3. HTTP yerel geliştirmede account/cart/staff cookie adlarını `__Host-` olmadan ve secure=false örnekle; production'da güvenli ad/flag korunur. CSRF dahil tam browser akışını belgele. Mevcut CI'da account/cart override'ları zaten vardır; sıfırdan icat etme.
4. Örnekler secret içermez; seed/preview/test token yalnız izole testte etkin olur.

**Kabul:** ayrı disposable Compose proje adıyla boş DB kur; sentetik satır ekle; container'ı volume silmeden kaldırıp yeniden oluştur; satır ve migration geçmişi kalır. Test mevcut kullanıcı volume'unu kullanmaz. Account ve staff HTTP giriş/çıkış; HTTPS production cookie kontrolü. **Kanıt:** compose config, image/PGDATA/mount bilgisi, kalıcılık sonucu. **Geri dönüş:** eski volume ve yedek korunur; `down -v` çözüm olarak önerilmez.

## 5. R02 — Görülen teklif, sipariş snapshot'ı ve sepet nesli

**Öncelik:** P0. **N:** N11/N12/N13. **Bağımlılık:** R00 ve #23 ile uzlaştırma.

**Dosyalar:** `J/checkout/CheckoutController.java`, `CheckoutService.java`, `CheckoutDraftRepository.java`; `J/order/OrderService.java`, `PaymentDomainService.java`; `J/cart/CartRepository.java`; `apps/storefront/lib/checkout-client.ts`, `apps/storefront/app/odeme/checkout-flow.tsx`, OpenAPI; `T/checkout/CheckoutIntegrationTests.java`, `T/order/OrderDomainIntegrationTests.java`, storefront E2E.

**Teklif:** CheckoutView'a istemcinin gördüğü immutable revision/fingerprint ekle; terms isteğine expected revision ekle. Sunucuda aynı transaction/uygun lock altında hem görülen revision hem yeni fiyat/adres/teslimat snapshot'ı doğrulanır. Uyuşmazlıkta güncel görünüm/409 ve yeniden onay gerekir. GET ile başka sekmenin draft'ı yenilemesi eski ekran onayını geçerli yapmaz. Sipariş oluşturma bu onayı ve aynı snapshot'ı kullanır; adres ve fiyatın ayrı anlarda okunmasıyla karışık snapshot oluşmaz.

**Sepet:** Siparişe bağlanan sepet/draft neslini tanımla. Ödeme beklerken müşterinin yeni alışverişi eski sipariş tarafından topluca temizlenmemeli. Tercih, siparişe ait sepet snapshot'ı ile aktif alışveriş neslini ayırmaktır; farklı tasarım seçilirse aynı SKU'yu silip tekrar ekleme dahil yeni niyeti koruduğu kanıtlanır. Sadece `quantity -= orderedQuantity` her senaryoyu çözmez. Eski callback yeni checkout'un onayını/süresini değiştiremez.

**Regresyonlar:** (a) A eski fiyatı görür; fiyat değişir; B GET ile draft'ı yeniler; A eski revision ile onay gönderir: reddedilir. (b) Toplam değişmeden adres/KDV/SKU değişir: yeniden onay. (c) Ödeme beklerken başka SKU eklenir: capture sonrası korunur. (d) Aynı SKU silinir/yeniden eklenir: yeni sepet kaybolmaz. (e) Expiry sonrası yeni checkout açılır, eski capture gelir: yeni draft kapanmaz. (f) Tekrar callback ve prepare→capture yarışı deadlock/çift etki üretmez.

**Migration:** nesil/revision alanı gerekirse additive Flyway; eski siparişleri güncel sepetle yanlış eşlemeyen backfill. **Bitiş:** DB ve browser iki sekme senaryoları geçer; OpenAPI/client birlikte güncellenir.

## 6. R03 — Kuponun gerçek sipariş yaşam döngüsü

**Öncelik:** P0. **N:** N10/N13/N14/N17. **Bağımlılık:** R02 ve #23 kupon düzeltmesi.

**Dosyalar:** `J/pricing/PricingService.java`, `CouponRepository.java`; `J/order/OrderService.java`, `PaymentDomainService.java`, `ReservationExpiryService.java`; pricing/order testleri; yeni Flyway gerekirse.

Quote yalnız önizlemedir; GET veya yeniden fiyatlama kupon hakkını tüketmez. Sipariş hazırlamada limit transaction içinde rezerve edilir, doğrulanmış capture'da tüketilir; ödeme ret/expiry/iptal ve geç ödeme için açık serbest bırakma politikası vardır. Önerilen durumlar HELD/CONSUMED/RELEASED; bunlar yeni tasarımdır, mevcut DB'de var sayılmaz. Aynı order key tekrarında ikinci hak kullanımı yoktur. Aynı kupon hakkını iki eşzamanlı sipariş alamaz.

PR #23'teki `consumeCoupon` güvenli tekrar davranışını koru; sadece bu metodu gelişi güzel prepare'a çağırıp başarısız ödeme haklarını sonsuza kadar tüketme. Rezerve+tüketilmiş toplam limit hesabı ve kupon bitiş zamanının bekleyen ödemeye etkisi yazılıdır. Kupon değişince eski hak bırakılır. Refund'da hakkın geri verilip verilmeyeceği işletme kararıdır.

**Kabul:** maxUses=1 ile iki müşteri prepare yarışır; yalnız biri indirim hakkı alır. Aynı anahtar tekrarı sayacı değiştirmez. Ret/expiry tekrarında tek serbest bırakma; capture/expiry yarışında negatif sayaç veya iki hak yok. 100 paralel quote hakkı tüketmez. Satır/KDV/kargo toplamları ve #23 regresyonları geçer. **Dış girdi:** refund sonrası kupon politikası; çekirdek testleri engellemez.

## 7. R04 — Gerçek worker yürütmesi ve kurtarma

**Öncelik:** P0. **N:** N13/N14/N18/N21. **Bağımlılık:** R02; provider yürütmesi R08'e bağlı.

**Dosyalar:** `J/order/ReservationExpiryService.java`, `ReconciliationQueueService.java`, `ReconciliationRepository.java`, `OrderProperties.java`, yeni scheduled worker'lar; application.yml; order testleri.

Expiry servisinin üretim zamanlayıcısını ekle. Bounded batch, feature flag, transaction ve çok instance üzerinde güvenli claim gerekir. Test yalnız expireDue'yu doğrudan çağırmamalı; zamanlayıcı etkin uygulamada süre dolan sipariş ilerlemelidir. Mevcut order→reservation lock sırasını bütün akışlarda uzlaştır.

Payment reconciliation kuyruğuna gerçek yürütücü, lease/lockedAt, süresi geçmiş PROCESSING kurtarma ve sahiplik/fencing ekle. Worker öldükten sonra yeni worker işi alabilmeli; eski worker yeni claim'i tamamlandı yapamamalı. Provider belirsiz durumunda önce sorgula; gerekli refund R11 üzerinden tekilleştirilir. Provider yokken işi sahte DONE yapma; açıklanmış bekleyen durum veya kontrollü retry kullan.

**Kabul:** iki worker tek işi alır; claim sonrası kill/restart iş kaybetmez; send/query sonrası timeout güvenli tekrarlanır; attempt/backoff/dead-letter limiti çalışır; expiry/capture yarışı siparişi yanlış PAID/EXPIRED yapmaz. **Operasyon:** pending age, oldest lease, dead count alarmı. **Dış girdi:** sağlayıcı sorgu/refund sözleşmesi yalnız o alt kabulü bekletir.

## 8. R05 — Yetki, proxy ve production güvenliği

**Öncelik:** P0. **N:** N09/N19/N21. **Bağımlılık:** R00, #23 rate-limit/CSRF.

**Dosyalar:** `J/account/AccountController.java`, `AccountSecurityConfiguration.java`, `AccountCsrfFilter.java`, `AccountRateLimitService.java`; `J/staff/StaffController.java`, `StaffAuthenticationFilter.java`; storefront/admin BFF route'ları; infra deployment ayarları; account/operations testleri.

Tek bir güvenilir istemci adresi politikası tanımla. Ingress istemciden gelen forwarded başlıklarını temizleyip kendisi ekler; backend yalnız bilinen proxy zincirini kabul eder. API internete doğrudan açık kalacaksa bu yol da test edilir. İstemci başlığının ilk değerini koşulsuz alma ve `trust all` ayarıyla problemi gizleme. Güncel canlı topoloji doğrulanmadan saldırının gerçekten mümkün olduğu iddiası kurulmaz.

Account ve staff limitlerini, kullanıcı+IP ve gerekli IP/genel sınırlamayı birlikte değerlendir; paylaşılan NAT tüm farklı hesapları yanlış kilitlememeli. Session iptali, rol değişince aktif oturum yetkisi, CSRF ve origin politikası backend'de doğrulanır. Bilinen public/private endpoint'leri listele; `.anyRequest().permitAll()` yerine kapalı varsayıma geçişte health/public/static ve servis hesabı yolları için test yaz.

Production başlangıcı preview/test-token/seed/uygunsuz cookie kombinasyonlarını reddetmeli veya release gate durdurmalıdır. Admin erişimi için güçlü oturum politikası; MFA uygulaması işletme/kimlik sağlayıcısı kararına göre ayrı alt teslim. Secret/PII log ve hata mesajları redakte edilir.

**Kabul:** sahte XFF değişimiyle limit aşılmaz; gerçek güvenilir proxy altında farklı müşteriler ayrılır; müşteri admin'e erişemez; SUPPORT finans/rol işlemi yapamaz; eksik CSRF reddedilir; preview kapalıyken token dönmez. **Dış girdi:** gerçek ingress/domain topolojisi; yerel negatif testleri engellemez.

## 9. R06 — 29 Harf vitrini, varyant ve satış birimi

**Öncelik:** P0. **N:** N02/N03/N04/N07/N08. **Bağımlılık:** R00; gerçek ürün kabulü R07 ile.

**Dosyalar:** `apps/storefront/lib/catalog-data.ts`, `lib/demo-catalog.ts`, `app/urun/[slug]/page.tsx`, `purchase-panel.tsx`, `product-gallery.tsx`, `app/components/store-product-card.tsx`, `app/cart/cart-provider.tsx`, `app/arama/page.tsx`, `packages/ui`, catalog/cart API DTO'ları ve OpenAPI.

Önce şirket sitesinin erişilebilir sayfaları ve yetkili logo/ürün varlıklarıyla bilgi mimarisini doğrula. Eski B2B metinlerini tüketici ekranına kopyalama. API modu ürün modelini demo tek-varyant varsayımından çıkar; tüm seçenek, SKU, fiyat, stok ve görselleri koru. Paket/adet sözleşmesini ERP eşlemesiyle belirt; integer sepet sınırını bilinçsiz float'a çevirmek yerine satılan birimin SKU'sunu tanımla. Ölçülü satış gerekiyorsa ayrı precision/step/min/max kararı ve Java/DB testleri gerekir.

Gerçek müşteri alanlarında “Backend katalog ürünü”, “sunucuda kalıcı”, “N12/N14” gibi geliştirme metinlerini kaldır; bunlar yalnız debug/preview'da kalabilir. “KDV dahil”, gerçek paket içeriği, gerçek stok durumu, onaylı teslimat ve destek bilgisi göster. Demo olmayan ürünü stok/fiyat bilinmiyorsa satılabilir gösterme.

Kategori ağacı, görsel kalite, mobil filtre, arama önerileri, sıfır sonuç ve URL filtre durumu tamamlanır. Yetkili görsel yoksa açık placeholder kullan; sahte rakip görseli/yorum/indirim sayacı ekleme.

**Kabul:** iki varyantta seçimle SKU/fiyat/görsel değişir; stoksuz ilk varyant diğerini engellemez; paket 5 adet ise fiyat ve sipariş/Netsis miktarı aynı semantiktedir; 390/1440 px, klavye ve hata durumları; 30 iş sorgusu; draft ve B2B fiyatı public çıktıda yok. **Dış girdi:** onaylı logo/galeri, pilot kategori/SKU ve birim eşlemesi.

## 10. R07 — Gerçek Netsis katalog ve stok mutabakatı

**Öncelik:** P0 satış kapısı. **N:** N05/N06/N07. **Bağımlılık:** mevcut sync temeli; R06 veri sözleşmesi.

**Dosyalar:** `J/catalog/sync/CatalogGateway.java`, `CatalogGatewayConfiguration.java`, `CatalogSyncService.java`, `CatalogProjectionWriter.java`, gerçek adapter için yeni sınıf; catalog sync testleri; `docs/gpt-5.6/N06-NETSIS-EXT-DOGRULAMA.md`.

Önce tam sürüm, REST/NetOpenX yöntemi, yetkili test host'u, auth, firma/şube/depo, B2C fiyat listesi, KDV/birim ve delta versiyon sözleşmesi sağlanır. Gizli değerler secret store'dadır. Endpoint, SQL tablo adı, depo veya fiyat listesi tahmin edilmez; Netsis'e doğrudan DB yazımı yoktur.

Full/delta adapter mevcut page/checkpoint/retry çekirdeğini kullanır. Eksik sayfa veya timeout, full sync sonunda toplu pasifleştirmeye dönüşmez. Eski revision yeni veriyi ezmez. SEO/galeri/yayın alanı korunur. Seçili depoların net satılabilir stok hesabı ve veri yaşı eşiği uygulanır.

Özellikle **yerel capture stok düşümü→Netsis export→sonraki sync** zincirini test et: aynı sipariş iki kez düşmemeli, ERP'ye henüz yansımayan eski stok sync'i yerel tüketimi geri açmamalı. Kaynak revision tek başına bu iş semantiğinin kanıtı değildir; kanal rezervasyonu/export durumu birlikte uzlaştırılır.

**Kabul:** kontrollü gerçek SKU full+delta iki tekrar; fiyat/KDV/birim/depo mutabakatı; timeout/restart; eski olay; tazelik aşımında checkout davranışı; redakte EXT kanıtı. **Eksik girdi varsa:** yalnız gerçek adapter/EXT bekler; test double sonuçları açıkça etiketlenir.

## 11. R08 — Ödeme sağlayıcısı ve müşteri sonucu

**Öncelik:** P0. **N:** N14. **Bağımlılık:** R02–R05; sandbox sözleşmesi.

**Dosyalar:** mevcut `J/order/PaymentDomainService.java`, `PaymentAttemptRepository.java`, `OrderController.java`; yeni payment gateway/adapter/webhook modülü; storefront ödeme/sonuç route'ları ve BFF; OpenAPI; provider contract/integration testleri.

Sağlayıcı seçimi ve sandbox bilgisine göre hosted/tokenized akışı uygula. Ödeme başlatma idempotency anahtarı, providerAttemptId ve merchant order bağı korunur. İmzalı ham webhook doğrulama, event dedup, tutar/para birimi kontrolü ve bilinmeyen olay/merchant reddi gerekir. Webhook kimliği ile provider işlem kimliği ayrı tutulur.

Browser başarı dönüşü siparişi PAID yapmaz. Bekleniyor/başarılı/ret/iptal ekranı sunucudan gelir; sorgulama sınırlı ve yeniden başlanabilir olmalıdır. Kart bilgisi DB/loglara girmez. İlk satışta sadece gerçekten çalışan ödeme yöntemleri gösterilir.

**Kabul:** gerçek sandbox 3DS başarı, ret, kullanıcının iptali, başlatma timeout'u, webhook önce/sonra browser, tekrar/geç webhook, yanlış imza/tutar/currency ve provider sorgusu. Tek tahsilat, tek stok etkisi. **Dış girdi:** sağlayıcı, merchant/sandbox, webhook doğrulama sözleşmesi, test callback domain'i. Canlı secret testte kullanılmaz.

## 12. R09 — Netsis sipariş/fatura ihracı

**Öncelik:** P0. **N:** N15. **Bağımlılık:** R07/R08; çekirdek outbox testleri önceden yapılabilir.

**Dosyalar:** yeni ERP order export modülü ve Flyway outbox; `J/order/PaymentDomainService.java`; mevcut jobs altyapısı; `apps/admin` entegrasyon ekranı; order history/fatura erişimi; OpenAPI.

Doğrulanmış ödeme olayıyla aynı DB transaction'ında export işi oluştur. Sabit dış order key, payload sürümü ve snapshot kullan; müşteri adresini export anında güncel hesap tablosundan yeniden üretme. Mapping belge tipi, müşteri/cari açma politikası, fatura türü, satır birimi/KDV/indirim/kargo ve depo bilgilerini kapsar.

ERP kabul edip cevap kaybolduğunda sorgu yap; aynı anahtar bulunursa belgeyi bağla. Desteklenmeyen sorgu/idempotency durumunda manuel uzlaştırma görevi gerekir, kör retry yapılmaz. Panel durum, son hata ve güvenli yeniden denemeyi gösterir. Fatura dosyası/linki müşteri sahipliğine bağlıdır.

**Kabul:** gerçek test belgesi; duplicate/timeout aynı belge; provider başarılı ERP kapalıyken sipariş kaybolmaz; export sonrası stock sync çift düşmez; fatura başka kullanıcıya açılamaz. **Dış girdi:** gerçek belge/fatura/cari mapping ve yetkili test ortamı. **Migration:** mevcut siparişleri tekrar export etmeyen rollout/backfill politikası.

## 13. R10 — Paketleme, kargo ve iptal operasyonu

**Öncelik:** P0. **N:** N16/N19. **Bağımlılık:** mevcut history; satış kabulü R08/R09.

**Dosyalar:** `J/orderhistory/OrderHistoryService.java`, `OrderHistoryRepository.java`, `OrderOperationsController.java`, yeni staff yetkili shipment API'si; `apps/admin`, `apps/storefront/app/hesabim` ilgili sayfalar; OpenAPI ve history/operations testleri.

Mevcut operasyon token'lı yolun servis entegrasyonu rolünü koru; token'ı personel browser'ına verme. Personel için session/rol/audit kontrollü toplama→paket→sevkiyat ekranı oluştur. Paket-sipariş satırı-adet bağlantısı ekle; toplam sevk sipariş miktarını aşamaz. Taşıyıcı, takip no, gönderim zamanı ve kaynak görünürdür. Yanlış/tehlikeli takip URL'si reddedilir.

İptal, ödeme iptali/refund ve sevkiyat durumuna göre kurallıdır. Henüz ödenmemiş sipariş, tahsil edilmiş ama sevk edilmemiş sipariş ve kargodaki ürün aynı işlem değildir. İptal/rezervasyon/capture yarışını test et. İlk sürüm manuel gerçek takip girdisi olabilir; taşıyıcı API'si varsa aynı modelde adapter kullanır.

**Kabul:** iki paket/satır dağılımı, kısmi sevk, fazla adet reddi, duplicate tracking, yetkisiz staff/müşteri reddi, müşteri timeline; sevk edilmiş ürünü yanlış iptal edememe. **Dış girdi:** taşıyıcı sözleşmesi, paket/desi kuralları, işletmenin iptal iş akışı.

## 14. R11 — Satır bazlı iade ve geri ödeme

**Öncelik:** P0. **N:** N17. **Bağımlılık:** R03/R08/R09/R10; domain önceden geliştirilebilir.

**Dosyalar:** yeni returns/refunds modülleri, Flyway tabloları; payment gateway refund/query; order snapshot/history; admin ve müşteri iade ekranları; OpenAPI.

Talep, satır/adet, neden, fiziksel kabul, iade kargosu ve parasal refund ayrı kayıtlardır. İade edilen toplam adet satırı; refund toplamı tahsilatın kalanını aşamaz. Dağıtım sipariş anındaki vergi/indirim snapshot'ından yapılır; güncel katalog fiyatı kullanılmaz. Kupon/kargo/taksit etkisi ve kuruş artıkları deterministiktir.

Refund intent önce kalıcılaşır; provider işlemi sabit anahtarla gönderilir; belirsiz yanıtta sorgulanır. İki personel aynı anda refund başlatınca ikinci ödeme oluşmaz. Fiziksel kabul olmadan stok artmaz; kabul edilen ürünün yeniden satılabilirliği ve Netsis iade hareketi açık durumdur. İade talepleri ve müşteri metinleri işletmenin onaylı politikasına bağlanır.

**Kabul:** tam/kısmi/karma KDV, birkaç seferde iade, eşzamanlı refund, duplicate webhook, provider timeout, ERP kapalıyken stok hareketi, geç ödeme refund'u. Gerçek sandbox refund referansı ve tek finansal etki kanıtı. **Dış girdi:** refund/provider, fiziksel kabul ve kargo/kupon politikası; hukuki süreler tahmin edilmez.

## 15. R12 — Personelin yönetebildiği mağaza

**Öncelik:** P0 temel operasyon; ileri analitik P1. **N:** N19. **Bağımlılık:** R05; ekran bazında R06/R09–R11.

**Dosyalar:** `apps/admin/app/admin-dashboard.tsx`, `apps/admin/lib/admin-client.ts`, `apps/admin/app/api/admin/[...path]/route.ts`, yeni admin alt sayfaları; `J/operations/AdminOperationsController.java`, staff/catalog/media/notification repository'leri; OpenAPI.

Mevcut tek dashboard'u ürün, medya, kampanya, sipariş, sevkiyat, iade, entegrasyon ve personel işlerine ayrılan gezinmeyle geliştir. Her liste filtre/pagination, loading/empty/error ve detay bağlantısı taşır. Kritik mutasyonlarda server validation, idempotency gereken yerde anahtar, audit aktörü ve işlem sebebi vardır.

Katalog yayın akışı taslak→önizleme→yayın şeklindedir. ERP fiyat/depo alanları read-only; editoryal değişiklik sync'te korunur. Medya gerçek upload→validation→storage→CDN→ürün ilişkisidir; yalnız storage sınıfının bulunması admin özelliği sayılmaz. Kampanya ve ücretsiz kargo aynı etkin kuraldan müşteri UI'sine gider.

B09 için notification retry kaydı ID ile doğrudan okunur; son 200 listeye bağlı yanıt kaldırılır. Mutasyon/audit transaction sınırı ve worker'ın hemen alması halinde dönen durum doğrulanır. Gönderilmiş bildirimi tekrar göndermek normal retry'dan farklı niyet olarak tasarlanır.

**Kabul:** yönetim/depo/destek/içerik/finans rol matrisi API ve browser'da; direkt API çağrısı UI kısıtını aşamaz; upload reddi; audit; 200'den eski retry doğru yanıt; ERP fiyatı korunur. Admin için Playwright script/config ve CI işi eklenir; yalnız admin build geçmesi yeterli değildir.

## 16. R13 — Bildirim ve iş kuyruğu teslimat güvenilirliği

**Öncelik:** P0. **N:** N18. **Bağımlılık:** mevcut notification; R04/R08–R11 olayları.

**Dosyalar:** `J/notification/NotificationWorker.java`, `NotificationQueueService.java`, `NotificationOutboxRepository.java`, `NotificationTemplateService.java`, `J/account/AccountMailService.java`, notification testleri ve application ayarları.

Mevcut outbox yeniden yazılmaz. Enqueue dedup, claim lease/fencing, stale recovery, retry ve manuel tekrar ayrı test edilir. Dış servis kabulü ile yerel SENT kaydı arasındaki crash boşluğu açıkça yönetilir: sağlayıcı destekliyorsa idempotency key/message ID ve sorgulama; SMTP'de tam exactly-once garanti verilemeyeceği belgelenir, duplicate riski görünür kılınır. Yeniden enqueue edilmemesi tek başına gerçek teslimat tekilliği değildir.

Şablonlar sipariş snapshot'ını kullanır; doğrulama/reset linkleri doğru production origin'i ve süreyi taşır. Log ve last_error alanına ham provider payload/token/PII yazılmaz. Transactional mesaj ile pazarlama izni ayrıdır. Sağlayıcı kapalıysa sahte SENT değil retry/blocked sonucu olur.

**Kabul:** rollback'te dış gönderim yok; worker restart, accepted-before-crash, lease süresi ve eski worker completion; kontrollü alıcıya doğrulama/reset/sipariş/kargo/iade teslimatı; bozuk link ve secret sızıntısı yok. **Dış girdi:** e-posta sağlayıcısı/domain doğrulaması ve kontrollü test alıcısı.

## 17. R14 — SEO, erişilebilirlik, performans ve ölçüm

**Öncelik:** P0 temel; optimizasyon iteratif. **N:** N20. **Bağımlılık:** R06; checkout ölçümü R08.

**Dosyalar:** storefront metadata/robots/sitemap, kategori/arama/ürün sayfaları, `packages/ui`, analytics olayları, Playwright/erişilebilirlik testleri ve CI; gerekli API/DB ölçüm araçları.

Canonical, sitemap ve Product/Breadcrumb verisi gerçek yayın durumundan üretilir; private/checkout/admin sayfaları indekslenmez. Varyant URL'si, pagination ve filtre kombinasyonlarının canonical politikası yazılır. Yanlış eski URL gerekiyorsa 301 mapping; B2B login/cari URL'leri tüketici ürünü sanılıp topluca yönlendirilmez.

Klavye ile menü/filtre/modal, focus restore, form label/error bağlantısı, ekran okuyucu durum mesajı, kontrast, 200% zoom ve 390 px taşma testi. Görsel boyutları ayrılır, responsive format/lazy load uygulanır; LCP görselini gereksiz geciktirme.

Ürün→sepet→checkout→tahsilat ölçümü PII olmadan, event tekilliğiyle kurulur. Tahsil edilmiş satış/refund/net satış tanımları ve İstanbul gün sınırı raporlanır. Tahmin ekranı veri azlığını ve yöntemi açıklar; gerçekleşen satış gibi sunmaz.

**Kabul:** SEO çıktısı ve erişim izolasyonu; kontrollü ölçüm LCP/CLS; gerçek INP için saha verisi yoksa BEKLIYOR. 1k/10k/50k sentetik SKU, normal ve kampanya yükünde p95/error/DB plan raporu. İndeks veya cache yalnız ölçülen sorgu ihtiyacıyla eklenir; rastgele tüm sütunlara indeks yok.

## 18. R15 — Staging, yedek, geçiş ve satış kabulü

**Öncelik:** P0 satış kapısı. **N:** N21/N22. **Bağımlılık:** R01–R14'ün satış için zorunlu kabulleri.

**Dosyalar:** `infra` release/deployment/backup/restore/runbook dosyaları, CI/CD, ilgili README ve yeni release kabul raporu. Eski Laravel Dockerfile/production verisi otomatik taşınmaz.

Staging/production secret ve DB ayrımı, güvenilir domain/proxy, test flag kontrolü ve immutable release kimliği kurulur. Şema değişikliği için ileri/geri uyumluluk ve rollout sırası belirlenir. Yedek oluşturmak yeterli değildir: izole DB'ye restore, migration version, sipariş/satır/toplam ve outbox mutabakatı gösterilir. RPO/RTO işletmeyle hedeflenir, prova süresiyle ölçülür.

Geçişte hangi alanın hangi sistemde yazıldığı, callback'lerin yönü, worker sahipliği, bekleyen siparişler ve eski perakende URL'leri listelenir. Cutover öncesi dry-run sayım ve tutar karşılaştırması; sonrasında hata/stock/export takibi yapılır. Rollback yeni siparişleri silmez veya tekrar tahsil/export etmez. B2B kendi kanalında çalışmaya devam eder.

**Tek release kabul zinciri:** anonim arama→varyant→sepet→hesap/adres→teklif onayı→3DS→tahsilat→Netsis belgesi→paket/kargo→kısmi iade→refund→stok/fatura mutabakatı→bildirim. Araya provider/ERP/mail kesintisi ve son-stok yarışı eklenir. Tüm kanıtlar aynı release SHA'sına bağlıdır.

**Bitiş:** açık P0 yok; dış kanıtlar, rollback ve restore tamam; işletme ürün/fiyat/kargo/iade/içerik kabulü kayıtlı; pilot yayın eylemi ve sonucu ayrıca kaydedilir. Mock/fixture ile gerçek satış açılmaz.

## 19. R16 — Satış sonrası büyüme

**Öncelik:** P1/P2. **N:** N23. **Bağımlılık:** R15.

| Özellik | Başlama koşulu | Kabul |
|---|---|---|
| Üyeliksiz ödeme | Gerçek checkout dönüşüm verisi ve güvenli sipariş erişimi tasarımı | Guest sipariş izolasyonu, iletişim doğrulama, hesap bağlama, duplicate önleme |
| Terk edilmiş sepet/stoğa gelince haber | Geçerli iletişim izni ve gerçek envanter olayı | İzin/iptal, tekil olay, satın alana eski hatırlatma gitmemesi |
| Yorum/soru-cevap | Moderasyon ve doğrulanmış alışveriş bağı | Sahte puan yok, rol/PII ve içerik geçmişi |
| Gelişmiş kampanya/paket ürün | Marj, stok ve vergi kuralları onaylı | Birlikte indirim önceliği, kısmi iade dağılımı, stok bileşeni |
| Trendyol/Hepsiburada satış kanalı | Yetkili kanal hesabı ve API sözleşmesi | SKU/fiyat/kanal sipariş mapping, tek stok etkisi, hata kuyruğu |
| Şubeden teslim/çok depo | Gerçek mağaza hazırlama ve transfer operasyonu | Şube rezervasyonu, teslim teyidi, iptal/transfer mutabakatı |
| Gelişmiş talep tahmini | Yeterli kaliteli satış ve stok verisi | Backtest, hata ölçümü, stok yokluğu etkisi, insan onayı |

Mobil uygulama, sadakat, çok dil/para birimi ve servis ayrımı ancak gerçek iş ihtiyacıyla ayrıca değerlendirilir. Temel satış akışının yerine büyüme özelliği yapılmaz.

## 20. Komutlar, kanıt ve PR bitiş tanımı

Aşağıdakiler uygulanacak doğrulama komutlarıdır; bu dokümantasyon turunda çalıştırıldıkları iddia edilmez. Repo wrapper/lockfile sürümleri kullanılmalı; Java, Docker ve Node ortamı önceden hazır olmalıdır.

```bash
# Repo kökünde
git status --short
git diff --check
./services/commerce-api/mvnw -B -f services/commerce-api/pom.xml verify

# Her birini ilgili çalışma dizininde çalıştır
# apps/storefront
npm ci --ignore-scripts --no-audit --no-fund
npm run typecheck
npm run build
npx playwright install --with-deps chromium
npm run test:ui

# apps/admin
npm ci --ignore-scripts --no-audit --no-fund
npm run typecheck
npm run build
# R12'de eklenen gerçek admin browser test komutu ayrıca çalıştırılır.

# contracts/openapi
npm ci --ignore-scripts --no-audit --no-fund
npm run generate
npm run typecheck
```

DB→API→browser ortamı `.github/workflows/platform-ci.yml` catalog-integration işiyle kurulur. Test fixture'ı yalnız izole DB'ye yüklenir. Browser testi yanlışlıkla fixture modunda koşup API kabulü diye sunulmaz. Canlı sisteme otomatik test siparişi, ödeme veya ERP yazımı yapılmaz.

Her PR'da: neden, değişen davranış, etkilenmiş yollar, migration/rollout/geri dönüş, gerçekten çalıştırılan testler, kanıt URL'si/commit, yapılmayan kontroller ve sonraki hazır kart bulunur. Finansal/stok/yetki hatasında test önce eski kodda başarısız, yeni kodda başarılı olmalıdır. Dokümantasyon değişikliğinde bağlantı/yol/diff doğrulaması yeterlidir; gereksiz runtime test iddiası üretilmez.

Önerilen ilerleme kaydı:

```text
Paket / N görevi / durum:
Base SHA / PR / değişiklik SHA:
Karşılanan kullanıcı davranışı:
Kod / DB / API / browser / EXT kanıtı:
Çalıştırılan komut ve sonuç:
Migration ve geri dönüş:
Kalan dış girdi / yapılmayan kabul:
Sıradaki bağımlılığı hazır paket:
```

## 21. Eksik dış girdiler ve sorumlular

| Girdi | Sahibi | Bloke ettiği kabul | Beklerken yapılabilecek |
|---|---|---|---|
| Logo, gerçek galeri, pilot kategori/SKU, satış birimi | İşletme/katalog ekibi | R06 gerçek içerik | UI/DTO/variant testleri |
| Netsis sürüm/auth/test firma/depo/B2C liste/delta | Netsis yetkilisi | R07/R09 EXT | Adapter sözleşmesi ve hata testleri |
| Ödeme sağlayıcısı/sandbox/callback | Finans/entegrasyon yetkilisi | R08/R11 EXT | Payment/refund domain ve negatif testler |
| Fatura/cari/belge mapping | Muhasebe/Netsis yetkilisi | R09 | Outbox/tekillik/timeout çekirdeği |
| Kargo tarife/desi/paket/iptal/iade politikası | Operasyon | R10/R11 | Paket/adet/rol akışları |
| Mail domain/provider/test alıcısı | Operasyon/teknik | R13 EXT | Şablon/retry/crash testleri |
| Domain/barındırma/proxy, RPO/RTO ve onaylı metinler | Teknik/işletme | R05/R15 production | Staging/runbook/restore hazırlığı |

Gizli değerler bu tabloya veya PR'a yazılmaz. Sorumlu/girdi durumu güncellenir. Bir dış bağımlılık diğer bağımsız geliştirmeleri durdurma gerekçesi değildir.
